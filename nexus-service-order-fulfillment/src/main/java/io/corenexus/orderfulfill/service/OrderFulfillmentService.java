package io.corenexus.orderfulfill.service;

import io.corenexus.core.api.PageResult;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.OrderCancelledPayload;
import io.corenexus.core.event.NexusEvents.OrderConvertedPayload;
import io.corenexus.core.event.NexusEvents.OrderSnapshotPayload;
import io.corenexus.core.event.NexusEvents.ServiceActivatedPayload;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxPublisher;
import io.corenexus.core.migration.LegacyBssSyncPort;
import io.corenexus.core.security.PiiMaskingUtils;
import io.corenexus.orderfulfill.client.RemoteLookupPort;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteParty;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteProduct;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteProductComponent;
import io.corenexus.orderfulfill.domain.NetworkResourcePool;
import io.corenexus.orderfulfill.domain.ProductOrder;
import io.corenexus.orderfulfill.domain.ProductOrderStatus;
import io.corenexus.orderfulfill.domain.ResourceFulfilmentTask;
import io.corenexus.orderfulfill.domain.ServiceOrder;
import io.corenexus.orderfulfill.domain.ServiceOrder.ServiceOrderStatus;
import io.corenexus.orderfulfill.domain.WiredOrderDetail;
import io.corenexus.orderfulfill.repository.NetworkResourcePoolRepository;
import io.corenexus.orderfulfill.repository.ProductOrderRepository;
import io.corenexus.orderfulfill.repository.ResourceFulfilmentTaskRepository;
import io.corenexus.orderfulfill.repository.ServiceOrderRepository;
import io.corenexus.orderfulfill.repository.WiredOrderDetailRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Orchestrates multi-business Product Orders, 1:N bundle decomposition, All-or-Nothing allocation, and Conversions.
 */
@Slf4j
@Service
public class OrderFulfillmentService {

  private static final Set<String> ALLOWED_CHANNELS =
      Set.of("WIRELESS", "WIRED", "BUNDLE", "MEDIA_IPTV", "AI_SUBSCRIPTION", "SLICE_6G");
  private static final Set<String> ALLOWED_ORDER_TYPES =
      Set.of("NEW", "CHANGE", "CANCEL", "ONE_STOP_CONVERSION");
  private static final Set<String> ALLOWED_RESOURCE_TYPES =
      Set.of("MSISDN", "USIM", "WIRED_PORT", "CPE_MODEM", "MEDIA_STB", "SLICE_6G_ID", "AI_ENTITLEMENT_KEY");
  private static final Pattern ZIP_PATTERN = Pattern.compile("^[0-9]{5}$");
  private static final Pattern CPE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{2,40}$");
  private static final DateTimeFormatter ORDER_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

  private final ProductOrderRepository orderRepository;
  private final WiredOrderDetailRepository wiredDetailRepository;
  private final ServiceOrderRepository serviceOrderRepository;
  private final NetworkResourcePoolRepository resourcePoolRepository;
  private final ResourceFulfilmentTaskRepository taskRepository;
  private final RemoteLookupPort remoteLookupPort;
  private final OutboxPublisher outboxPublisher;
  private final ResourceClaimStrategy resourceClaimStrategy;
  private final LegacyBssSyncPort legacyBssSyncPort;
  private final Executor remoteValidationExecutor;
  private final TransactionTemplate transactionTemplate;

  public OrderFulfillmentService(
      ProductOrderRepository orderRepository,
      WiredOrderDetailRepository wiredDetailRepository,
      ServiceOrderRepository serviceOrderRepository,
      NetworkResourcePoolRepository resourcePoolRepository,
      ResourceFulfilmentTaskRepository taskRepository,
      RemoteLookupPort remoteLookupPort,
      OutboxPublisher outboxPublisher,
      ResourceClaimStrategy resourceClaimStrategy,
      LegacyBssSyncPort legacyBssSyncPort,
      @Qualifier("remoteValidationExecutor") Executor remoteValidationExecutor,
      PlatformTransactionManager transactionManager
  ) {
    this.orderRepository = orderRepository;
    this.wiredDetailRepository = wiredDetailRepository;
    this.serviceOrderRepository = serviceOrderRepository;
    this.resourcePoolRepository = resourcePoolRepository;
    this.taskRepository = taskRepository;
    this.remoteLookupPort = remoteLookupPort;
    this.outboxPublisher = outboxPublisher;
    this.resourceClaimStrategy = resourceClaimStrategy;
    this.legacyBssSyncPort = legacyBssSyncPort;
    this.remoteValidationExecutor = remoteValidationExecutor;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
  }

  public OrderDetailView createOrder(CreateOrderCommand command) {
    Optional<ProductOrder> existing = orderRepository.findByIdempotencyKey(command.idempotencyKey());
    if (existing.isPresent()) {
      return buildSingleView(existing.get());
    }

    validateBaseOrderRequest(command);

    String offeringCode = normalizeBlank(command.offeringCode());
    String partnerCode = normalizeBlank(command.partnerCode());
    String sourceOrderNo = normalizeBlank(command.sourceOrderNo());

    RemoteValidationContext validation = executeParallelRemoteValidations(
        command.partyId(), command.productCode(), command.orderChannel(), offeringCode, partnerCode);

    validateWiredInstallSpecIfRequired(command, validation.product());

    try {
      return transactionTemplate.execute(status ->
          persistOrderAndOutbox(command, validation.party(), validation.product(), offeringCode, partnerCode, sourceOrderNo));
    } catch (DataIntegrityViolationException ex) {
      log.info("동시 동일 멱등키 요청 감지 - 기존 주문 반환: idempotencyKey={}", command.idempotencyKey());
      return orderRepository.findByIdempotencyKey(command.idempotencyKey())
          .map(this::buildSingleView)
          .orElseThrow(() -> ex);
    }
  }

  private RemoteValidationContext executeParallelRemoteValidations(
      Long partyId,
      String productCode,
      String orderChannel,
      String offeringCode,
      String partnerCode
  ) {
    CompletableFuture<RemoteParty> partyFuture = CompletableFuture.supplyAsync(
        () -> remoteLookupPort.fetchParty(partyId), remoteValidationExecutor);
    CompletableFuture<RemoteProduct> productFuture = CompletableFuture.supplyAsync(
        () -> remoteLookupPort.fetchProduct(productCode), remoteValidationExecutor);
    CompletableFuture<Void> partnerFuture = partnerCode != null
        ? CompletableFuture.runAsync(() -> remoteLookupPort.verifyPartner(partnerCode), remoteValidationExecutor)
        : CompletableFuture.completedFuture(null);

    try {
      CompletableFuture.allOf(partyFuture, productFuture, partnerFuture).get(4, TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "원격 도메인 검증이 중단되었습니다.");
    } catch (TimeoutException ex) {
      throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "원격 도메인 검증 시간이 초과되었습니다.");
    } catch (ExecutionException ex) {
      throw unwrapExecutionException(ex.getCause());
    }

    RemoteParty party = partyFuture.join();
    if (!party.active()) {
      throw new BusinessException(ErrorCode.INVALID_PARTY_STATUS, "정지 또는 해지 상태의 고객은 청약할 수 없습니다.");
    }
    RemoteProduct product = productFuture.join();
    if (!product.isOrderable() || !product.supportsChannel(orderChannel)) {
      throw new BusinessException(ErrorCode.PRODUCT_NOT_AVAILABLE, "판매·배포 중지되었거나 주문 채널과 맞지 않는 상품입니다.");
    }
    if (offeringCode != null) {
      remoteLookupPort.verifyOffering(offeringCode, product.productCode());
    }
    return new RemoteValidationContext(party, product);
  }

  private RuntimeException unwrapExecutionException(Throwable cause) {
    Throwable root = (cause instanceof CompletionException && cause.getCause() != null) ? cause.getCause() : cause;
    if (root instanceof BusinessException be) {
      return be;
    }
    return new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "외부 도메인 연계 중 일시 오류가 발생했습니다.");
  }

  private OrderDetailView persistOrderAndOutbox(
      CreateOrderCommand command,
      RemoteParty party,
      RemoteProduct product,
      String offeringCode,
      String partnerCode,
      String sourceOrderNo
  ) {
    Optional<ProductOrder> existing = orderRepository.findByIdempotencyKey(command.idempotencyKey());
    if (existing.isPresent()) {
      return buildSingleView(existing.get());
    }

    String orderType = command.orderType().toUpperCase();
    if ("CHANGE".equals(orderType) || "ONE_STOP_CONVERSION".equals(orderType)) {
      return handleChangeOrConversion(command, party, product, offeringCode, partnerCode, sourceOrderNo, orderType);
    }

    String orderNo = generateOrderNo(command.orderChannel());
    ProductOrder order = new ProductOrder(
        orderNo,
        command.idempotencyKey(),
        party.partyId(),
        command.billingAccountId(),
        null,
        product.productCode(),
        offeringCode,
        partnerCode,
        command.orderChannel().toUpperCase(),
        orderType
    );
    order.transitionTo(ProductOrderStatus.VALIDATED, null);
    order.transitionTo(ProductOrderStatus.IN_PROGRESS, null);
    order = orderRepository.save(order);

    WiredOrderDetail wiredDetail = persistWiredDetailIfPresent(orderNo, command);

    List<ComponentTarget> targets = buildComponentTargets(product);
    List<ServiceOrder> createdServiceOrders = new ArrayList<>();
    List<ResourceFulfilmentTask> createdTasks = new ArrayList<>();
    List<String> claimedResourceIds = new ArrayList<>();

    for (int i = 0; i < targets.size(); i++) {
      ComponentTarget target = targets.get(i);
      String serviceOrderNo = targets.size() == 1 ? "SO-" + orderNo : "SO-" + orderNo + "-" + (i + 1);
      ServiceOrder serviceOrder = new ServiceOrder(serviceOrderNo, orderNo, target.cfsSpecCode());
      serviceOrder.transitionTo(ServiceOrderStatus.ALLOCATING);
      serviceOrder = serviceOrderRepository.save(serviceOrder);
      createdServiceOrders.add(serviceOrder);

      List<String> requiredTypes = resolveRequiredResourceTypes(target.lineType(), target.rfsSpecCode());
      for (String resourceType : requiredTypes) {
        boolean isFieldWired = "WIRED_PORT".equals(resourceType);
        Optional<String> claimed = resourceClaimStrategy.claimFirstAvailable(
            resourceType, isFieldWired ? "RESERVED" : "ASSIGNED", orderNo);
        if (claimed.isEmpty()) {
          // All-or-Nothing rollback for resources already acquired by earlier components in this bundle.
          for (String acquiredId : claimedResourceIds) {
            resourcePoolRepository.releaseResource(acquiredId);
          }
          String reason = "가용 네트워크 자원(" + resourceType + ")이 소진되어 일괄 할당이 롤백되었습니다.";
          createdTasks.add(taskRepository.save(new ResourceFulfilmentTask(
              serviceOrderNo, isFieldWired ? "WIRED_FIELD" : resolveAutoFulfilmentType(target.lineType()),
              null, "FAILED", reason)));
          for (ServiceOrder so : createdServiceOrders) {
            so.transitionTo(ServiceOrderStatus.ROLLED_BACK);
          }
          order.transitionTo(ProductOrderStatus.FAILED, reason);
          publishOrderSnapshot(order);
          legacyBssSyncPort.mirrorOrderToBss(orderNo, orderType, order.getOrderStatus().name());
          return toView(order, wiredDetail, createdServiceOrders, List.of());
        }

        String resourceId = claimed.get();
        claimedResourceIds.add(resourceId);
        if (isFieldWired) {
          String maskedAddr = wiredDetail != null
              ? PiiMaskingUtils.maskAddress(wiredDetail.getInstallAddress())
              : "현장설치";
          createdTasks.add(taskRepository.save(new ResourceFulfilmentTask(
              serviceOrderNo, "WIRED_FIELD", resourceId, "ALLOCATED",
              "유선 현장 개통 대기 - 설치지역: " + maskedAddr)));
        } else {
          createdTasks.add(taskRepository.save(new ResourceFulfilmentTask(
              serviceOrderNo, resolveAutoFulfilmentType(target.lineType()), resourceId, "COMPLETED",
              target.lineType() + " 자원 자동 프로비저닝 완료")));
        }
      }
    }

    boolean hasPendingWiredTask = createdTasks.stream().anyMatch(t -> "ALLOCATED".equals(t.getTaskStatus()));
    if (hasPendingWiredTask) {
      for (ServiceOrder so : createdServiceOrders) {
        boolean soHasPending = createdTasks.stream()
            .anyMatch(t -> t.getServiceOrderNo().equals(so.getServiceOrderNo()) && "ALLOCATED".equals(t.getTaskStatus()));
        if (!soHasPending) {
          so.transitionTo(ServiceOrderStatus.ACTIVATED);
        }
      }
      publishOrderSnapshot(order);
    } else {
      for (ServiceOrder so : createdServiceOrders) {
        so.transitionTo(ServiceOrderStatus.ACTIVATED);
      }
      completeOrderAndOutboxActivation(order, createdServiceOrders.get(0));
    }

    legacyBssSyncPort.mirrorOrderToBss(order.getOrderNo(), orderType, order.getOrderStatus().name());
    log.info("MSA 청약 접수 및 1:N/다중자원 Outbox 적재 - orderNo: {}, status: {}, services: {}",
        order.getOrderNo(), order.getOrderStatus(), createdServiceOrders.size());
    return toView(order, wiredDetail, createdServiceOrders, claimedResourceIds);
  }

  private OrderDetailView handleChangeOrConversion(
      CreateOrderCommand command,
      RemoteParty party,
      RemoteProduct product,
      String offeringCode,
      String partnerCode,
      String sourceOrderNo,
      String orderType
  ) {
    if (sourceOrderNo == null) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "변경/전환 오더는 원주문번호(sourceOrderNo)가 필수입니다.");
    }
    ProductOrder sourceOrder = orderRepository.findById(sourceOrderNo)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "원주문을 찾을 수 없습니다: " + sourceOrderNo));
    if (!sourceOrder.getPartyId().equals(party.partyId())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "원주문의 고객과 요청 고객이 일치하지 않습니다.");
    }
    if (sourceOrder.getOrderStatus() != ProductOrderStatus.COMPLETED) {
      throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION,
          "완료 상태(COMPLETED)의 주문만 변경/원스톱 전환이 가능합니다.");
    }

    String orderNo = generateOrderNo(command.orderChannel());
    ProductOrder newOrder = new ProductOrder(
        orderNo,
        command.idempotencyKey(),
        party.partyId(),
        command.billingAccountId() != null ? command.billingAccountId() : sourceOrder.getBillingAccountId(),
        sourceOrderNo,
        product.productCode(),
        offeringCode,
        partnerCode,
        command.orderChannel().toUpperCase(),
        orderType
    );
    newOrder.transitionTo(ProductOrderStatus.VALIDATED, null);
    newOrder.transitionTo(ProductOrderStatus.IN_PROGRESS, null);
    newOrder = orderRepository.save(newOrder);

    WiredOrderDetail wiredDetail = persistWiredDetailIfPresent(orderNo, command);
    List<ServiceOrder> sourceSos = serviceOrderRepository.findByProductOrderNoOrderByServiceOrderNoAsc(sourceOrderNo);
    List<ResourceFulfilmentTask> sourceTasks = sourceSos.isEmpty()
        ? List.of()
        : taskRepository.findByServiceOrderNoIn(sourceSos.stream().map(ServiceOrder::getServiceOrderNo).toList());

    List<String> finalResources = new ArrayList<>();
    ServiceOrder newSo = new ServiceOrder("SO-" + orderNo, orderNo, product.cfsSpecCode());
    newSo.transitionTo(ServiceOrderStatus.ALLOCATING);
    newSo = serviceOrderRepository.save(newSo);

    if ("CHANGE".equals(orderType)) {
      for (ResourceFulfilmentTask oldTask : sourceTasks) {
        if (oldTask.getResourceId() != null && "COMPLETED".equals(oldTask.getTaskStatus())) {
          resourcePoolRepository.reassignOrderNo(oldTask.getResourceId(), orderNo);
          taskRepository.save(new ResourceFulfilmentTask(
              newSo.getServiceOrderNo(), "CHANGE_CARRYOVER", oldTask.getResourceId(),
              "COMPLETED", "기존 자원 승계 요금/상품 변경 (" + sourceOrderNo + ")"));
          oldTask.updateTaskStatus("RELEASED", "신규 오더(" + orderNo + ")로 자원 승계됨");
          finalResources.add(oldTask.getResourceId());
        }
      }
    } else {
      // ONE_STOP_CONVERSION: allocate target resource first; only release old resources on success.
      List<String> targetResourceTypes = resolveRequiredResourceTypes(product.lineType(), product.rfsSpecCode());
      for (String resourceType : targetResourceTypes) {
        Optional<String> claimed = resourceClaimStrategy.claimFirstAvailable(resourceType, "ASSIGNED", orderNo);
        if (claimed.isEmpty()) {
          for (String acquiredId : finalResources) {
            resourcePoolRepository.releaseResource(acquiredId);
          }
          String reason = "원스톱 전환용 자원(" + resourceType + ") 소진으로 전환에 실패했습니다.";
          taskRepository.save(new ResourceFulfilmentTask(
              newSo.getServiceOrderNo(), "ONE_STOP_CONVERT", null, "FAILED", reason));
          newSo.transitionTo(ServiceOrderStatus.ROLLED_BACK);
          newOrder.transitionTo(ProductOrderStatus.FAILED, reason);
          publishOrderSnapshot(newOrder);
          return toView(newOrder, wiredDetail, List.of(newSo), List.of());
        }
        String resId = claimed.get();
        finalResources.add(resId);
        taskRepository.save(new ResourceFulfilmentTask(
            newSo.getServiceOrderNo(), "ONE_STOP_CONVERT", resId, "COMPLETED",
            "원스톱 망전환 개통 완료 (원주문: " + sourceOrderNo + ")"));
      }
      for (ResourceFulfilmentTask oldTask : sourceTasks) {
        if (oldTask.getResourceId() != null) {
          resourcePoolRepository.releaseResource(oldTask.getResourceId());
        }
        if ("COMPLETED".equals(oldTask.getTaskStatus()) || "ALLOCATED".equals(oldTask.getTaskStatus())) {
          oldTask.updateTaskStatus("RELEASED", "원스톱 전환 완료로 구자원 회수 (" + orderNo + ")");
        }
      }
    }

    sourceOrder.transitionTo(ProductOrderStatus.CONVERTED, orderType + " 전환 -> " + orderNo);
    for (ServiceOrder oldSo : sourceSos) {
      if (oldSo.getServiceStatus() != ServiceOrderStatus.ROLLED_BACK) {
        oldSo.transitionTo(ServiceOrderStatus.ROLLED_BACK);
      }
    }
    publishOrderSnapshot(sourceOrder);

    newSo.transitionTo(ServiceOrderStatus.ACTIVATED);
    newOrder.transitionTo(ProductOrderStatus.COMPLETED, null);
    publishOrderSnapshot(newOrder);
    outboxPublisher.publish("PRODUCT_ORDER", newOrder.getOrderNo(), EventTopics.ORDER_EVENTS,
        new ServiceActivatedPayload(
            newOrder.getOrderNo(), newSo.getServiceOrderNo(), newOrder.getPartyId(),
            newOrder.getProductCode(), newOrder.getOfferingCode(), newOrder.getPartnerCode(),
            LocalDate.now(), newOrder.getBillingAccountId()));
    outboxPublisher.publish("PRODUCT_ORDER", newOrder.getOrderNo(), EventTopics.ORDER_EVENTS,
        new OrderConvertedPayload(
            newOrder.getOrderNo(), sourceOrderNo, newOrder.getPartyId(),
            newOrder.getBillingAccountId(), orderType, newOrder.getProductCode(), LocalDate.now()));

    legacyBssSyncPort.mirrorOrderToBss(newOrder.getOrderNo(), orderType, newOrder.getOrderStatus().name());
    return toView(newOrder, wiredDetail, List.of(newSo), finalResources);
  }

  @Transactional(readOnly = true)
  public WiredFeasibilityView checkWiredFeasibility(String installZip, String cpeModelCode) {
    boolean zipValid = installZip != null && ZIP_PATTERN.matcher(installZip.trim()).matches();
    boolean cpeValid = cpeModelCode != null && CPE_PATTERN.matcher(cpeModelCode.trim()).matches();
    long availablePorts = resourcePoolRepository.countByResourceTypeAndAllocStatus("WIRED_PORT", "AVAILABLE");
    boolean feasible = zipValid && cpeValid && availablePorts > 0;
    String reason = feasible
        ? "설치 가능 지역 및 가용 포트 확인 완료"
        : (!zipValid ? "유효하지 않은 우편번호 형식입니다." : !cpeValid ? "유효하지 않은 단말 모델입니다." : "가용 유선 포트가 소진되었습니다.");
    return new WiredFeasibilityView(feasible, availablePorts, reason);
  }

  @Transactional
  public TaskView completeWiredTask(Long taskId, String engineerMemo) {
    ResourceFulfilmentTask task = getModifiableWiredTask(taskId);
    if (task.getResourceId() != null && resourcePoolRepository.confirmReservedResource(task.getResourceId()) == 0) {
      throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION, "예약 상태의 유선 자원을 확정할 수 없습니다.");
    }
    String memo = (engineerMemo == null || engineerMemo.isBlank()) ? "현장 개통 및 단말 연동 완료" : engineerMemo.trim();
    task.updateTaskStatus("COMPLETED", memo);

    ServiceOrder currentSo = serviceOrderRepository.findById(task.getServiceOrderNo())
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "서비스 오더를 찾을 수 없습니다."));
    ProductOrder order = orderRepository.findById(currentSo.getProductOrderNo())
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "상품 오더를 찾을 수 없습니다."));

    List<ServiceOrder> allSos = serviceOrderRepository.findByProductOrderNoOrderByServiceOrderNoAsc(order.getOrderNo());
    List<ResourceFulfilmentTask> allTasks = taskRepository.findByServiceOrderNoIn(
        allSos.stream().map(ServiceOrder::getServiceOrderNo).toList());

    boolean currentSoHasPending = allTasks.stream()
        .anyMatch(t -> t.getServiceOrderNo().equals(currentSo.getServiceOrderNo())
            && "ALLOCATED".equals(t.getTaskStatus()));
    if (!currentSoHasPending && currentSo.getServiceStatus() != ServiceOrderStatus.ACTIVATED) {
      currentSo.transitionTo(ServiceOrderStatus.ACTIVATED);
    }

    boolean anyOrderPending = allTasks.stream().anyMatch(t -> "ALLOCATED".equals(t.getTaskStatus()));
    if (!anyOrderPending) {
      completeOrderAndOutboxActivation(order, allSos.get(0));
    }
    return toTaskView(task);
  }

  @Transactional
  public TaskView failWiredTask(Long taskId, String failureReason) {
    ResourceFulfilmentTask failedTask = getModifiableWiredTask(taskId);
    String reason = (failureReason == null || failureReason.isBlank()) ? "현장 선로 인입 불가" : failureReason.trim();
    failedTask.updateTaskStatus("FAILED", reason);

    ServiceOrder currentSo = serviceOrderRepository.findById(failedTask.getServiceOrderNo())
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "서비스 오더를 찾을 수 없습니다."));
    ProductOrder order = orderRepository.findById(currentSo.getProductOrderNo())
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "상품 오더를 찾을 수 없습니다."));

    // Compensate ALL sibling service orders and allocated resources for the product order.
    List<ServiceOrder> allSos = serviceOrderRepository.findByProductOrderNoOrderByServiceOrderNoAsc(order.getOrderNo());
    List<ResourceFulfilmentTask> allTasks = taskRepository.findByServiceOrderNoIn(
        allSos.stream().map(ServiceOrder::getServiceOrderNo).toList());
    for (ResourceFulfilmentTask t : allTasks) {
      if (t.getResourceId() != null) {
        resourcePoolRepository.releaseResource(t.getResourceId());
      }
      if (!t.getTaskId().equals(failedTask.getTaskId())
          && ("COMPLETED".equals(t.getTaskStatus()) || "ALLOCATED".equals(t.getTaskStatus()))) {
        t.updateTaskStatus("RELEASED", "결합/현장 개통 실패로 연계 자원 일괄 원복");
      }
    }
    for (ServiceOrder so : allSos) {
      if (so.getServiceStatus() != ServiceOrderStatus.ROLLED_BACK) {
        so.transitionTo(ServiceOrderStatus.ROLLED_BACK);
      }
    }
    order.transitionTo(ProductOrderStatus.FAILED, reason);
    publishOrderSnapshot(order);
    return toTaskView(failedTask);
  }

  @Transactional
  public OrderDetailView cancelCompletedOrder(String orderNo, String reason) {
    ProductOrder order = orderRepository.findById(orderNo)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "주문을 찾을 수 없습니다: " + orderNo));
    order.transitionTo(ProductOrderStatus.CANCELLED,
        (reason == null || reason.isBlank()) ? "당일 청약 철회 보상 취소" : reason.trim());

    List<ServiceOrder> serviceOrders = serviceOrderRepository.findByProductOrderNoOrderByServiceOrderNoAsc(orderNo);
    if (serviceOrders.isEmpty()) {
      throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "서비스 오더를 찾을 수 없습니다.");
    }
    for (ServiceOrder so : serviceOrders) {
      if (so.getServiceStatus() != ServiceOrderStatus.ROLLED_BACK) {
        so.transitionTo(ServiceOrderStatus.ROLLED_BACK);
      }
    }
    List<ResourceFulfilmentTask> tasks = taskRepository.findByServiceOrderNoIn(
        serviceOrders.stream().map(ServiceOrder::getServiceOrderNo).toList());
    for (ResourceFulfilmentTask task : tasks) {
      if (task.getResourceId() != null) {
        resourcePoolRepository.releaseResource(task.getResourceId());
      }
      if ("COMPLETED".equals(task.getTaskStatus()) || "ALLOCATED".equals(task.getTaskStatus())) {
        task.updateTaskStatus("RELEASED", "당일 취소 보상 자원 회수");
      }
    }

    publishOrderSnapshot(order);
    outboxPublisher.publish("PRODUCT_ORDER", orderNo, EventTopics.ORDER_EVENTS,
        new OrderCancelledPayload(
            order.getOrderNo(),
            serviceOrders.get(0).getServiceOrderNo(),
            order.getPartyId(),
            order.getFailureReason(),
            LocalDate.now()));
    legacyBssSyncPort.mirrorOrderToBss(orderNo, "CANCEL", "CANCELLED");
    log.info("당일 취소 보상 Saga 완료 및 Outbox 발행 - orderNo: {}", orderNo);
    return buildSingleView(order);
  }

  @Transactional(readOnly = true)
  public PageResult<OrderDetailView> listOrders(int page, int size) {
    Page<ProductOrder> orderPage = orderRepository.findAllByOrderByCreatedAtDesc(
        PageResult.pageRequest(page, size));
    List<ProductOrder> orders = orderPage.getContent();
    if (orders.isEmpty()) {
      return new PageResult<>(List.of(), orderPage.getNumber(), orderPage.getSize(),
          orderPage.getTotalElements(), orderPage.getTotalPages());
    }
    List<String> orderNos = orders.stream().map(ProductOrder::getOrderNo).toList();
    Map<String, WiredOrderDetail> wiredMap = wiredDetailRepository.findByOrderNoIn(orderNos).stream()
        .collect(Collectors.toMap(WiredOrderDetail::getOrderNo, Function.identity()));
    List<ServiceOrder> allSos = serviceOrderRepository.findByProductOrderNoIn(orderNos);
    Map<String, List<ServiceOrder>> serviceMap = allSos.stream()
        .collect(Collectors.groupingBy(ServiceOrder::getProductOrderNo));

    List<String> soNos = allSos.stream().map(ServiceOrder::getServiceOrderNo).toList();
    Map<String, List<ResourceFulfilmentTask>> tasksBySo = soNos.isEmpty()
        ? Map.of()
        : taskRepository.findByServiceOrderNoIn(soNos).stream()
            .collect(Collectors.groupingBy(ResourceFulfilmentTask::getServiceOrderNo));

    return PageResult.map(orderPage, o -> {
      List<ServiceOrder> sos = serviceMap.getOrDefault(o.getOrderNo(), List.of());
      List<String> resIds = sos.stream()
          .flatMap(so -> tasksBySo.getOrDefault(so.getServiceOrderNo(), List.of()).stream())
          .map(ResourceFulfilmentTask::getResourceId)
          .filter(id -> id != null && !id.isBlank())
          .toList();
      return toView(o, wiredMap.get(o.getOrderNo()), sos, resIds);
    });
  }

  @Transactional(readOnly = true)
  public OrderDetailView getOrder(String orderNo) {
    ProductOrder order = orderRepository.findById(orderNo)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "주문을 찾을 수 없습니다."));
    return buildSingleView(order);
  }

  @Transactional
  public ResourcePoolView registerResource(String resourceId, String resourceType) {
    if (!ALLOWED_RESOURCE_TYPES.contains(resourceType)) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 자원 유형입니다.");
    }
    if (resourcePoolRepository.existsById(resourceId)) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "이미 등록된 자원 ID입니다.");
    }
    NetworkResourcePool saved = resourcePoolRepository.save(new NetworkResourcePool(resourceId, resourceType, "AVAILABLE"));
    return new ResourcePoolView(saved.getResourceId(), saved.getResourceType(), saved.getAllocStatus(), saved.getAssignedOrderNo());
  }

  @Transactional(readOnly = true)
  public PageResult<ResourcePoolView> listResources(int page, int size) {
    return PageResult.from(resourcePoolRepository.findAllProjected(PageResult.pageRequest(page, size)));
  }

  @Transactional(readOnly = true)
  public PageResult<TaskView> listTasks(int page, int size) {
    return PageResult.map(
        taskRepository.findAllByOrderByUpdatedAtDesc(PageResult.pageRequest(page, size)),
        this::toTaskView);
  }

  private WiredOrderDetail persistWiredDetailIfPresent(String orderNo, CreateOrderCommand command) {
    if (command.wiredSpec() == null) {
      return null;
    }
    return wiredDetailRepository.save(new WiredOrderDetail(
        orderNo,
        command.wiredSpec().installZip().trim(),
        command.wiredSpec().installAddress().trim(),
        command.wiredSpec().preferredDate(),
        command.wiredSpec().cpeModelCode().trim(),
        true
    ));
  }

  private List<ComponentTarget> buildComponentTargets(RemoteProduct product) {
    if ("BUNDLE".equalsIgnoreCase(product.lineType())
        && product.components() != null && !product.components().isEmpty()) {
      return product.components().stream()
          .map(c -> new ComponentTarget(
              c.componentProductCode(), c.lineType(), c.cfsSpecCode(), c.rfsSpecCode()))
          .toList();
    }
    return List.of(new ComponentTarget(
        product.productCode(), product.lineType(), product.cfsSpecCode(), product.rfsSpecCode()));
  }

  private List<String> resolveRequiredResourceTypes(String lineType, String rfsSpecCode) {
    String rfs = rfsSpecCode == null ? "" : rfsSpecCode.toUpperCase();
    if (rfs.contains("DUAL-WIRELESS")) {
      return List.of("MSISDN", "USIM");
    }
    if (rfs.contains("DUAL-WIRED")) {
      return List.of("WIRED_PORT", "CPE_MODEM");
    }
    if (rfs.contains("USIM") || "USIM".equalsIgnoreCase(lineType)) {
      return List.of("USIM");
    }
    if (rfs.contains("STB") || rfs.contains("MEDIA") || "MEDIA_IPTV".equalsIgnoreCase(lineType)) {
      return List.of("MEDIA_STB");
    }
    if (rfs.contains("SLICE") || "SLICE_6G".equalsIgnoreCase(lineType)) {
      return List.of("SLICE_6G_ID");
    }
    if (rfs.contains("AI-KEY") || "AI_SUBSCRIPTION".equalsIgnoreCase(lineType)) {
      return List.of("AI_ENTITLEMENT_KEY");
    }
    if (rfs.contains("CPE")) {
      return List.of("CPE_MODEM");
    }
    return "WIRED".equalsIgnoreCase(lineType) ? List.of("WIRED_PORT") : List.of("MSISDN");
  }

  private String resolveAutoFulfilmentType(String lineType) {
    if ("MEDIA_IPTV".equalsIgnoreCase(lineType)) {
      return "MEDIA_AUTO";
    }
    if ("AI_SUBSCRIPTION".equalsIgnoreCase(lineType)) {
      return "AI_PROVISION";
    }
    if ("SLICE_6G".equalsIgnoreCase(lineType)) {
      return "SLICE_6G_ALLOC";
    }
    return "WIRELESS_AUTO";
  }

  private void completeOrderAndOutboxActivation(ProductOrder order, ServiceOrder primarySo) {
    order.transitionTo(ProductOrderStatus.COMPLETED, null);
    publishOrderSnapshot(order);
    outboxPublisher.publish("PRODUCT_ORDER", order.getOrderNo(), EventTopics.ORDER_EVENTS,
        new ServiceActivatedPayload(
            order.getOrderNo(),
            primarySo.getServiceOrderNo(),
            order.getPartyId(),
            order.getProductCode(),
            order.getOfferingCode(),
            order.getPartnerCode(),
            LocalDate.now(),
            order.getBillingAccountId()));
  }

  private void publishOrderSnapshot(ProductOrder order) {
    outboxPublisher.publish("PRODUCT_ORDER", order.getOrderNo(), EventTopics.ORDER_EVENTS,
        new OrderSnapshotPayload(
            order.getOrderNo(),
            order.getPartyId(),
            order.getProductCode(),
            order.getOfferingCode(),
            order.getPartnerCode(),
            order.getOrderChannel(),
            order.getOrderStatus().name(),
            order.getBillingAccountId()));
  }

  private ResourceFulfilmentTask getModifiableWiredTask(Long taskId) {
    ResourceFulfilmentTask task = taskRepository.findById(taskId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "개통 작업 내역을 찾을 수 없습니다."));
    if (!"ALLOCATED".equals(task.getTaskStatus())) {
      throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION,
          "현재 상태(" + task.getTaskStatus() + ")에서는 개통 완료/실패 처리를 할 수 없습니다.");
    }
    return task;
  }

  private void validateBaseOrderRequest(CreateOrderCommand command) {
    if (command.idempotencyKey() == null || command.idempotencyKey().isBlank()) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "멱등키(idempotencyKey)는 필수입니다.");
    }
    String channel = command.orderChannel() == null ? "" : command.orderChannel().toUpperCase();
    String orderType = command.orderType() == null ? "" : command.orderType().toUpperCase();
    if (!ALLOWED_CHANNELS.contains(channel) || !ALLOWED_ORDER_TYPES.contains(orderType)) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "유효하지 않은 주문 채널 또는 유형입니다.");
    }
    if ("WIRED".equals(channel)) {
      validateWiredSpecFields(command.wiredSpec());
    }
  }

  private void validateWiredInstallSpecIfRequired(CreateOrderCommand command, RemoteProduct product) {
    boolean hasWiredComponent = "WIRED".equalsIgnoreCase(command.orderChannel())
        || ("BUNDLE".equalsIgnoreCase(product.lineType()) && product.components().stream()
            .anyMatch(c -> "WIRED".equalsIgnoreCase(c.lineType())));
    if (hasWiredComponent) {
      validateWiredSpecFields(command.wiredSpec());
    }
  }

  private void validateWiredSpecFields(WiredOrderSpec spec) {
    if (spec == null || spec.installAddress() == null || spec.installAddress().isBlank()
        || spec.installZip() == null || spec.installZip().isBlank()
        || spec.preferredDate() == null || spec.cpeModelCode() == null || spec.cpeModelCode().isBlank()) {
      throw new BusinessException(ErrorCode.WIRED_FEASIBILITY_FAILED, "유선 청약 필수 정보가 누락되었습니다.");
    }
    if (!spec.lineCheckPass()
        || !ZIP_PATTERN.matcher(spec.installZip().trim()).matches()
        || spec.installAddress().trim().length() < 5
        || !CPE_PATTERN.matcher(spec.cpeModelCode().trim()).matches()
        || spec.preferredDate().isBefore(LocalDate.now())) {
      throw new BusinessException(ErrorCode.WIRED_FEASIBILITY_FAILED, "서버 측 유선 선로/주소/단말 가용성 검증에 실패했습니다.");
    }
  }

  private OrderDetailView buildSingleView(ProductOrder order) {
    WiredOrderDetail wired = wiredDetailRepository.findById(order.getOrderNo()).orElse(null);
    List<ServiceOrder> serviceOrders = serviceOrderRepository.findByProductOrderNoOrderByServiceOrderNoAsc(order.getOrderNo());
    List<String> resourceIds = serviceOrders.isEmpty()
        ? List.of()
        : taskRepository.findByServiceOrderNoIn(
                serviceOrders.stream().map(ServiceOrder::getServiceOrderNo).toList()).stream()
            .map(ResourceFulfilmentTask::getResourceId)
            .filter(id -> id != null && !id.isBlank())
            .toList();
    return toView(order, wired, serviceOrders, resourceIds);
  }

  private OrderDetailView toView(
      ProductOrder order,
      WiredOrderDetail wired,
      List<ServiceOrder> serviceOrders,
      List<String> allocatedResources
  ) {
    WiredDetailDto wiredDto = wired == null ? null : new WiredDetailDto(
        wired.getInstallZip(),
        PiiMaskingUtils.maskAddress(wired.getInstallAddress()),
        wired.getPreferredDate(),
        wired.getCpeModelCode(),
        "Y".equalsIgnoreCase(wired.getLineCheckPass())
    );
    ServiceOrder primary = serviceOrders.isEmpty() ? null : serviceOrders.get(0);
    List<ServiceOrderView> soViews = serviceOrders.stream()
        .map(so -> new ServiceOrderView(so.getServiceOrderNo(), so.getCfsSpecCode(), so.getServiceStatus().name()))
        .toList();
    return new OrderDetailView(
        order.getOrderNo(),
        order.getIdempotencyKey(),
        order.getPartyId(),
        order.getProductCode(),
        order.getOfferingCode(),
        order.getPartnerCode(),
        order.getOrderChannel(),
        order.getOrderType(),
        order.getOrderStatus().name(),
        order.getFailureReason(),
        primary != null ? primary.getServiceOrderNo() : null,
        primary != null ? primary.getServiceStatus().name() : null,
        wiredDto,
        order.getCreatedAt(),
        order.getUpdatedAt(),
        order.getBillingAccountId(),
        order.getSourceOrderNo(),
        soViews,
        allocatedResources
    );
  }

  private TaskView toTaskView(ResourceFulfilmentTask task) {
    return new TaskView(
        task.getTaskId(),
        task.getServiceOrderNo(),
        task.getFulfilmentType(),
        task.getResourceId(),
        task.getTaskStatus(),
        task.getEngineerMemo(),
        task.getUpdatedAt()
    );
  }

  private String normalizeBlank(String value) {
    return (value == null || value.isBlank()) ? null : value.trim();
  }

  private String generateOrderNo(String channel) {
    String prefix = switch (channel.toUpperCase()) {
      case "WIRED" -> "ORDW";
      case "BUNDLE" -> "ORDB";
      case "MEDIA_IPTV" -> "ORDV";
      case "AI_SUBSCRIPTION" -> "ORDA";
      case "SLICE_6G" -> "ORDS";
      default -> "ORDM";
    };
    String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    return prefix + "-" + LocalDate.now().format(ORDER_DATE_FMT) + "-" + suffix;
  }

  private record ComponentTarget(String productCode, String lineType, String cfsSpecCode, String rfsSpecCode) {}

  private record RemoteValidationContext(RemoteParty party, RemoteProduct product) {}

  public record WiredFeasibilityView(boolean feasible, long availableWiredPorts, String reason) {}

  public record ServiceOrderView(String serviceOrderNo, String cfsSpecCode, String serviceStatus) {}

  public record CreateOrderCommand(
      String idempotencyKey,
      Long partyId,
      String productCode,
      String offeringCode,
      String partnerCode,
      String orderChannel,
      String orderType,
      WiredOrderSpec wiredSpec,
      Long billingAccountId,
      String sourceOrderNo
  ) {
    public CreateOrderCommand(
        String idempotencyKey,
        Long partyId,
        String productCode,
        String offeringCode,
        String partnerCode,
        String orderChannel,
        String orderType,
        WiredOrderSpec wiredSpec
    ) {
      this(idempotencyKey, partyId, productCode, offeringCode, partnerCode, orderChannel, orderType, wiredSpec, null, null);
    }
  }

  public record WiredOrderSpec(
      String installZip,
      String installAddress,
      LocalDate preferredDate,
      String cpeModelCode,
      boolean lineCheckPass
  ) {}

  public record WiredDetailDto(
      String installZip,
      String maskedInstallAddress,
      LocalDate preferredDate,
      String cpeModelCode,
      boolean lineCheckPass
  ) {}

  public record OrderDetailView(
      String orderNo,
      String idempotencyKey,
      Long partyId,
      String productCode,
      String offeringCode,
      String partnerCode,
      String orderChannel,
      String orderType,
      String orderStatus,
      String failureReason,
      String serviceOrderNo,
      String serviceStatus,
      WiredDetailDto wiredDetail,
      LocalDateTime createdAt,
      LocalDateTime updatedAt,
      Long billingAccountId,
      String sourceOrderNo,
      List<ServiceOrderView> serviceOrders,
      List<String> allocatedResources
  ) {}

  public record ResourcePoolView(
      String resourceId,
      String resourceType,
      String allocStatus,
      String assignedOrderNo
  ) {}

  public record TaskView(
      Long taskId,
      String serviceOrderNo,
      String fulfilmentType,
      String resourceId,
      String taskStatus,
      String engineerMemo,
      LocalDateTime updatedAt
  ) {}
}
