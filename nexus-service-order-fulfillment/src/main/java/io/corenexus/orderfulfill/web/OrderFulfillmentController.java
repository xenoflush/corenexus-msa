package io.corenexus.orderfulfill.web;

import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.api.PageResult;
import io.corenexus.orderfulfill.service.OrderFulfillmentService;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.CreateOrderCommand;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.OrderDetailView;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.ResourcePoolView;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.TaskView;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.WiredFeasibilityView;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.WiredOrderSpec;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for Product Order (Wireless/Wired/Media/AI/6G/Bundle), Service Order, and Fulfilment.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class OrderFulfillmentController {

  private final OrderFulfillmentService service;

  @GetMapping("/orders")
  public ApiResponse<PageResult<OrderDetailView>> listOrders(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(service.listOrders(page, size));
  }

  @GetMapping("/orders/{orderNo}")
  public ApiResponse<OrderDetailView> getOrder(@PathVariable String orderNo) {
    return ApiResponse.ok(service.getOrder(orderNo));
  }

  @GetMapping("/orders/wired-feasibility")
  public ApiResponse<WiredFeasibilityView> checkWiredFeasibility(
      @RequestParam String installZip,
      @RequestParam String cpeModelCode
  ) {
    return ApiResponse.ok(service.checkWiredFeasibility(installZip, cpeModelCode));
  }

  @PostMapping("/orders")
  public ApiResponse<OrderDetailView> createOrder(@Valid @RequestBody OrderPayload payload) {
    WiredOrderSpec wiredSpec = payload.wiredSpec() == null ? null : new WiredOrderSpec(
        payload.wiredSpec().installZip(),
        payload.wiredSpec().installAddress(),
        payload.wiredSpec().preferredDate(),
        payload.wiredSpec().cpeModelCode(),
        payload.wiredSpec().lineCheckPass()
    );
    return ApiResponse.ok("상품 청약이 처리되었습니다.", service.createOrder(new CreateOrderCommand(
        payload.idempotencyKey(),
        payload.partyId(),
        payload.productCode(),
        payload.offeringCode(),
        payload.partnerCode(),
        payload.orderChannel(),
        payload.orderType(),
        wiredSpec,
        payload.billingAccountId(),
        payload.sourceOrderNo()
    )));
  }

  @PostMapping("/orders/{orderNo}/cancel")
  public ApiResponse<OrderDetailView> cancelOrder(
      @PathVariable String orderNo,
      @Valid @RequestBody(required = false) MemoPayload payload
  ) {
    return ApiResponse.ok(
        "당일 취소 보상 Saga가 처리되었습니다.",
        service.cancelCompletedOrder(orderNo, payload != null ? payload.reasonOrMemo() : null));
  }

  @GetMapping("/fulfillment/resources")
  public ApiResponse<PageResult<ResourcePoolView>> listResources(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(service.listResources(page, size));
  }

  @PostMapping("/fulfillment/resources")
  public ApiResponse<ResourcePoolView> addResource(@Valid @RequestBody ResourcePayload payload) {
    return ApiResponse.ok("네트워크 자원이 등록되었습니다.",
        service.registerResource(payload.resourceId().trim(), payload.resourceType().trim()));
  }

  @GetMapping("/fulfillment/tasks")
  public ApiResponse<PageResult<TaskView>> listTasks(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(service.listTasks(page, size));
  }

  @PostMapping("/fulfillment/tasks/{taskId}/complete")
  public ApiResponse<TaskView> completeTask(
      @PathVariable Long taskId,
      @Valid @RequestBody(required = false) MemoPayload payload
  ) {
    return ApiResponse.ok("개통 작업이 완료 처리되었습니다.",
        service.completeWiredTask(taskId, payload != null ? payload.reasonOrMemo() : null));
  }

  @PostMapping("/fulfillment/tasks/{taskId}/fail")
  public ApiResponse<TaskView> failTask(
      @PathVariable Long taskId,
      @Valid @RequestBody(required = false) MemoPayload payload
  ) {
    return ApiResponse.ok("개통 실패 및 자원 원복이 처리되었습니다.",
        service.failWiredTask(taskId, payload != null ? payload.reasonOrMemo() : null));
  }

  public record OrderPayload(
      @NotBlank @Size(max = 64) String idempotencyKey,
      @NotNull @Positive Long partyId,
      @NotBlank @Size(max = 40) String productCode,
      @Size(max = 40) String offeringCode,
      @Size(max = 40) String partnerCode,
      @NotBlank @Pattern(regexp = "WIRELESS|WIRED|BUNDLE|MEDIA_IPTV|AI_SUBSCRIPTION|SLICE_6G") String orderChannel,
      @NotBlank @Pattern(regexp = "NEW|CHANGE|CANCEL|ONE_STOP_CONVERSION") String orderType,
      @Valid WiredPayload wiredSpec,
      @Positive Long billingAccountId,
      @Size(max = 40) String sourceOrderNo
  ) {}

  public record WiredPayload(
      @Size(max = 10) String installZip,
      @Size(max = 255) String installAddress,
      LocalDate preferredDate,
      @Size(max = 40) String cpeModelCode,
      boolean lineCheckPass
  ) {}

  public record ResourcePayload(
      @NotBlank @Size(max = 60) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String resourceId,
      @NotBlank @Pattern(regexp = "MSISDN|USIM|WIRED_PORT|CPE_MODEM|MEDIA_STB|SLICE_6G_ID|AI_ENTITLEMENT_KEY") String resourceType
  ) {}

  public record MemoPayload(@Size(max = 300) String reasonOrMemo) {}
}
