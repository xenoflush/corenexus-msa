package io.corenexus.orderfulfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.ProductPublishedPayload;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.core.security.NexusJwtTokenProvider;
import io.corenexus.orderfulfill.client.RemoteLookupPort;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteParty;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteProduct;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteProductComponent;
import io.corenexus.orderfulfill.client.Resilience4jRemoteLookupAdapter;
import io.corenexus.orderfulfill.domain.NetworkResourcePool;
import io.corenexus.orderfulfill.domain.ProductOrderStatus;
import io.corenexus.orderfulfill.domain.ServiceOrder.ServiceOrderStatus;
import io.corenexus.orderfulfill.messaging.OrderCatalogEventConsumer;
import io.corenexus.orderfulfill.repository.NetworkResourcePoolRepository;
import io.corenexus.orderfulfill.repository.ProductOrderRepository;
import io.corenexus.orderfulfill.repository.ResourceFulfilmentTaskRepository;
import io.corenexus.orderfulfill.repository.ServiceOrderRepository;
import io.corenexus.orderfulfill.repository.WiredOrderDetailRepository;
import io.corenexus.orderfulfill.service.OrderFulfillmentService;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.CreateOrderCommand;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.OrderDetailView;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.WiredOrderSpec;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:order_stage4;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "nexus.messaging.mode=local"
})
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class BundleAndConversionOrderTest {

  private final OrderFulfillmentService orderService;
  private final ProductOrderRepository orderRepository;
  private final ServiceOrderRepository serviceOrderRepository;
  private final WiredOrderDetailRepository wiredDetailRepository;
  private final ResourceFulfilmentTaskRepository taskRepository;
  private final NetworkResourcePoolRepository resourcePoolRepository;
  private final OutboxEventRepository outboxEventRepository;
  private final ObjectMapper objectMapper;
  private final NexusJwtTokenProvider tokenProvider;

  @MockBean
  private RemoteLookupPort remoteLookupPort;

  BundleAndConversionOrderTest(
      OrderFulfillmentService orderService,
      ProductOrderRepository orderRepository,
      ServiceOrderRepository serviceOrderRepository,
      WiredOrderDetailRepository wiredDetailRepository,
      ResourceFulfilmentTaskRepository taskRepository,
      NetworkResourcePoolRepository resourcePoolRepository,
      OutboxEventRepository outboxEventRepository,
      ObjectMapper objectMapper,
      NexusJwtTokenProvider tokenProvider
  ) {
    this.orderService = orderService;
    this.orderRepository = orderRepository;
    this.serviceOrderRepository = serviceOrderRepository;
    this.wiredDetailRepository = wiredDetailRepository;
    this.taskRepository = taskRepository;
    this.resourcePoolRepository = resourcePoolRepository;
    this.outboxEventRepository = outboxEventRepository;
    this.objectMapper = objectMapper;
    this.tokenProvider = tokenProvider;
  }

  @BeforeEach
  void resetState() {
    taskRepository.deleteAll();
    serviceOrderRepository.deleteAll();
    wiredDetailRepository.deleteAll();
    orderRepository.deleteAll();
    resourcePoolRepository.deleteAll();
    outboxEventRepository.deleteAll();
  }

  @Test
  void bundleOrderDecomposesIntoMultipleServiceOrdersAndCompletesOnFieldWorkFinish() {
    when(remoteLookupPort.fetchParty(1L)).thenReturn(new RemoteParty(1L, "김넥서스", "ACTIVE", true));
    when(remoteLookupPort.fetchProduct("IPTV-GIGA-BUNDLE")).thenReturn(new RemoteProduct(
        "IPTV-GIGA-BUNDLE", "유무선 결합", "BUNDLE", new BigDecimal("56000"),
        "CFS-BND", "RFS-BND", true, "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED",
        List.of(
            new RemoteProductComponent("GIGA-1G", "1G 인터넷", "WIRED", "CFS-FTTH", "RFS-PORT-OLT", 1, true),
            new RemoteProductComponent("IPTV-UHD", "IPTV", "MEDIA_IPTV", "CFS-IPTV", "RFS-MEDIA-STB", 2, true)
        )));

    resourcePoolRepository.save(new NetworkResourcePool("OLT-PORT-901", "WIRED_PORT", "AVAILABLE"));
    resourcePoolRepository.save(new NetworkResourcePool("STB-901", "MEDIA_STB", "AVAILABLE"));

    OrderDetailView created = orderService.createOrder(new CreateOrderCommand(
        "IDEMP-BND-1", 1L, "IPTV-GIGA-BUNDLE", null, null, "BUNDLE", "NEW",
        new WiredOrderSpec("04550", "서울 중구 을지로 100", LocalDate.now().plusDays(1), "ONT-AX6000", true),
        77L, null));

    assertThat(created.orderStatus()).isEqualTo(ProductOrderStatus.IN_PROGRESS.name());
    assertThat(created.billingAccountId()).isEqualTo(77L);
    assertThat(created.serviceOrders()).hasSize(2);
    assertThat(created.serviceOrders()).extracting(OrderFulfillmentService.ServiceOrderView::serviceStatus)
        .containsExactlyInAnyOrder(ServiceOrderStatus.ALLOCATING.name(), ServiceOrderStatus.ACTIVATED.name());
    assertThat(created.allocatedResources()).containsExactlyInAnyOrder("OLT-PORT-901", "STB-901");

    var wiredTask = taskRepository.findAll().stream()
        .filter(t -> "ALLOCATED".equals(t.getTaskStatus()))
        .findFirst()
        .orElseThrow();
    orderService.completeWiredTask(wiredTask.getTaskId(), "현장 설치 완료");

    OrderDetailView completed = orderService.getOrder(created.orderNo());
    assertThat(completed.orderStatus()).isEqualTo(ProductOrderStatus.COMPLETED.name());
    assertThat(completed.serviceOrders())
        .allMatch(so -> ServiceOrderStatus.ACTIVATED.name().equals(so.serviceStatus()));
    assertThat(outboxEventRepository.findAll())
        .anyMatch(ev -> "OrderSnapshotPayload".equals(ev.getEventType())
            && ev.getAggregateId().equals(created.orderNo())
            && ev.getPayloadJson().contains("\"billingAccountId\":77"));
    assertThat(outboxEventRepository.findAll())
        .anyMatch(ev -> "ServiceActivatedPayload".equals(ev.getEventType())
            && ev.getAggregateId().equals(created.orderNo())
            && ev.getPayloadJson().contains("\"billingAccountId\":77"));
  }

  @Test
  void allOrNothingRollbackReleasesPreviouslyAcquiredResourceWhenSecondResourceExhausted() {
    when(remoteLookupPort.fetchParty(2L)).thenReturn(new RemoteParty(2L, "이유심", "ACTIVE", true));
    when(remoteLookupPort.fetchProduct("DUAL-5G")).thenReturn(new RemoteProduct(
        "DUAL-5G", "5G 유심패키지", "WIRELESS", new BigDecimal("69000"),
        "CFS-5G", "RFS-DUAL-WIRELESS", true, "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", List.of()));

    resourcePoolRepository.save(new NetworkResourcePool("MSISDN-ROLLBACK-01", "MSISDN", "AVAILABLE"));
    // Intentionally leave USIM pool empty so second resource step fails.

    OrderDetailView failed = orderService.createOrder(new CreateOrderCommand(
        "IDEMP-ROLLBACK-1", 2L, "DUAL-5G", null, null, "WIRELESS", "NEW", null));

    assertThat(failed.orderStatus()).isEqualTo(ProductOrderStatus.FAILED.name());
    assertThat(failed.failureReason()).contains("USIM");
    assertThat(failed.allocatedResources()).isEmpty();

    NetworkResourcePool msisdnAfter = resourcePoolRepository.findById("MSISDN-ROLLBACK-01").orElseThrow();
    assertThat(msisdnAfter.getAllocStatus()).isEqualTo("AVAILABLE");
    assertThat(msisdnAfter.getAssignedOrderNo()).isNull();
    assertThat(serviceOrderRepository.findByProductOrderNoOrderByServiceOrderNoAsc(failed.orderNo()))
        .allMatch(so -> so.getServiceStatus() == ServiceOrderStatus.ROLLED_BACK);
  }

  @Test
  void draftProductRejectedWhenOrdering() {
    when(remoteLookupPort.fetchParty(3L)).thenReturn(new RemoteParty(3L, "박드래프트", "ACTIVE", true));
    when(remoteLookupPort.fetchProduct("DRAFT-AI")).thenReturn(new RemoteProduct(
        "DRAFT-AI", "미배포 AI 상품", "AI_SUBSCRIPTION", new BigDecimal("19900"),
        "CFS-AI", "RFS-AI-KEY", false, "MOBILE_BRAND", "SUBSCRIPTION", BigDecimal.TEN, "DRAFT", List.of()));

    assertThatThrownBy(() -> orderService.createOrder(new CreateOrderCommand(
        "IDEMP-DRAFT-1", 3L, "DRAFT-AI", null, null, "AI_SUBSCRIPTION", "NEW", null)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.PRODUCT_NOT_AVAILABLE);

    when(remoteLookupPort.fetchProduct("RETIRED-5G")).thenReturn(new RemoteProduct(
        "RETIRED-5G", "판매종료 5G", "WIRELESS", new BigDecimal("59000"),
        "CFS-5G", "RFS-MSISDN-5G", false, "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, "RETIRED", List.of()));
    assertThatThrownBy(() -> orderService.createOrder(new CreateOrderCommand(
        "IDEMP-RETIRED-1", 3L, "RETIRED-5G", null, null, "WIRELESS", "NEW", null)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.PRODUCT_NOT_AVAILABLE);
  }

  @Test
  void changeCarriesOverResourceAndOneStopConversionPreservesOldResourceOnFailure() {
    when(remoteLookupPort.fetchParty(4L)).thenReturn(new RemoteParty(4L, "최전환", "ACTIVE", true));
    when(remoteLookupPort.fetchProduct("5GX-OLD")).thenReturn(new RemoteProduct(
        "5GX-OLD", "5GX 기존", "WIRELESS", new BigDecimal("79000"), "CFS-5G", "RFS-MSISDN-5G", true));
    when(remoteLookupPort.fetchProduct("5GX-NEW")).thenReturn(new RemoteProduct(
        "5GX-NEW", "5GX 신규", "WIRELESS", new BigDecimal("89000"), "CFS-5G", "RFS-MSISDN-5G", true));
    when(remoteLookupPort.fetchProduct("6G-SLICE-B2B")).thenReturn(new RemoteProduct(
        "6G-SLICE-B2B", "6G B2B", "SLICE_6G", new BigDecimal("290000"),
        "CFS-6G", "RFS-SLICE-6G", true, "B2B_LINK_BRAND", "USAGE_TIER", new BigDecimal("500"), "PUBLISHED", List.of()));

    resourcePoolRepository.save(new NetworkResourcePool("MSISDN-CARRY-01", "MSISDN", "AVAILABLE"));
    OrderDetailView source = orderService.createOrder(new CreateOrderCommand(
        "IDEMP-SRC-1", 4L, "5GX-OLD", null, null, "WIRELESS", "NEW", null, 88L, null));
    assertThat(source.orderStatus()).isEqualTo(ProductOrderStatus.COMPLETED.name());

    OrderDetailView changed = orderService.createOrder(new CreateOrderCommand(
        "IDEMP-CHG-1", 4L, "5GX-NEW", null, null, "WIRELESS", "CHANGE", null, null, source.orderNo()));
    assertThat(changed.orderStatus()).isEqualTo(ProductOrderStatus.COMPLETED.name());
    assertThat(changed.billingAccountId()).isEqualTo(88L);
    assertThat(resourcePoolRepository.findById("MSISDN-CARRY-01").orElseThrow().getAssignedOrderNo())
        .isEqualTo(changed.orderNo());
    assertThat(orderRepository.findById(source.orderNo()).orElseThrow().getOrderStatus())
        .isEqualTo(ProductOrderStatus.CONVERTED);

    // Attempt ONE_STOP_CONVERSION while SLICE_6G_ID pool is exhausted: must preserve MSISDN-CARRY-01!
    OrderDetailView convFailed = orderService.createOrder(new CreateOrderCommand(
        "IDEMP-CONV-FAIL", 4L, "6G-SLICE-B2B", null, null, "SLICE_6G", "ONE_STOP_CONVERSION",
        null, 88L, changed.orderNo()));
    assertThat(convFailed.orderStatus()).isEqualTo(ProductOrderStatus.FAILED.name());
    assertThat(orderRepository.findById(changed.orderNo()).orElseThrow().getOrderStatus())
        .isEqualTo(ProductOrderStatus.COMPLETED);
    assertThat(resourcePoolRepository.findById("MSISDN-CARRY-01").orElseThrow().getAllocStatus())
        .isEqualTo("ASSIGNED");

    // Replenish SLICE_6G_ID resource and succeed conversion: old MSISDN released, new slice assigned.
    resourcePoolRepository.save(new NetworkResourcePool("SLICE6G-901", "SLICE_6G_ID", "AVAILABLE"));
    OrderDetailView convOk = orderService.createOrder(new CreateOrderCommand(
        "IDEMP-CONV-OK", 4L, "6G-SLICE-B2B", null, null, "SLICE_6G", "ONE_STOP_CONVERSION",
        null, 88L, changed.orderNo()));
    assertThat(convOk.orderStatus()).isEqualTo(ProductOrderStatus.COMPLETED.name());
    assertThat(resourcePoolRepository.findById("MSISDN-CARRY-01").orElseThrow().getAllocStatus())
        .isEqualTo("AVAILABLE");
    assertThat(resourcePoolRepository.findById("SLICE6G-901").orElseThrow().getAssignedOrderNo())
        .isEqualTo(convOk.orderNo());
    assertThat(outboxEventRepository.findAll())
        .anyMatch(ev -> "OrderConvertedPayload".equals(ev.getEventType())
            && ev.getAggregateId().equals(convOk.orderNo()));
  }

  @Test
  void catalogPublishEventImmediatelyEvictsCaffeineProductCache() throws Exception {
    AtomicInteger fetchCount = new AtomicInteger(0);
    HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
    server.createContext("/api/v1/epc/products/P-LIVE-01", exchange -> {
      int hit = fetchCount.incrementAndGet();
      String lifecycle = hit == 1 ? "DRAFT" : "PUBLISHED";
      boolean active = hit > 1;
      String body = "{\"data\":{\"productCode\":\"P-LIVE-01\",\"productName\":\"AI상품\",\"lineType\":\"AI_SUBSCRIPTION\","
          + "\"monthlyFee\":14900,\"cfsSpecCode\":\"CFS-AI\",\"rfsSpecCode\":\"RFS-AI-KEY\",\"active\":" + active
          + ",\"entityBrand\":\"MOBILE_BRAND\",\"pricingModel\":\"SUBSCRIPTION\",\"unitPrice\":10,"
          + "\"lifecycleStatus\":\"" + lifecycle + "\",\"components\":[]}}";
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, bytes.length);
      try (OutputStream os = exchange.getResponseBody()) {
        os.write(bytes);
      }
    });
    server.start();
    try {
      String baseUrl = "http://localhost:" + server.getAddress().getPort();
      Resilience4jRemoteLookupAdapter adapter = new Resilience4jRemoteLookupAdapter(
          objectMapper, tokenProvider, baseUrl, baseUrl);
      OrderCatalogEventConsumer consumer = new OrderCatalogEventConsumer(adapter, objectMapper);

      RemoteProduct first = adapter.fetchProduct("P-LIVE-01");
      RemoteProduct cachedHit = adapter.fetchProduct("P-LIVE-01");
      assertThat(first.lifecycleStatus()).isEqualTo("DRAFT");
      assertThat(cachedHit.isOrderable()).isFalse();
      assertThat(fetchCount.get()).isEqualTo(1);

      String payloadJson = objectMapper.writeValueAsString(new ProductPublishedPayload(
          "P-LIVE-01", "AI상품", "AI_SUBSCRIPTION", "MOBILE_BRAND", "SUBSCRIPTION",
          new BigDecimal("14900"), BigDecimal.TEN, 2, "PUBLISHED", true));
      consumer.handleEvent(new EventEnvelope(
          UUID.randomUUID().toString(),
          "ProductPublishedPayload",
          "EPC_PRODUCT",
          "P-LIVE-01",
          EventTopics.CATALOG_EVENTS,
          "trace-1",
          Instant.now(),
          payloadJson));

      RemoteProduct refreshed = adapter.fetchProduct("P-LIVE-01");
      assertThat(fetchCount.get()).isEqualTo(2);
      assertThat(refreshed.lifecycleStatus()).isEqualTo("PUBLISHED");
      assertThat(refreshed.isOrderable()).isTrue();
    } finally {
      server.stop(0);
    }
  }
}
