package io.corenexus.orderfulfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.orderfulfill.client.RemoteLookupPort;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteParty;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteProduct;
import io.corenexus.orderfulfill.service.OrderFulfillmentService;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.CreateOrderCommand;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.OrderDetailView;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.WiredOrderSpec;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:order_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
@Transactional
class OrderFulfillmentServiceTest {

  private final OrderFulfillmentService orderService;
  private final OutboxEventRepository outboxRepository;

  @MockBean
  private RemoteLookupPort remoteLookupPort;

  OrderFulfillmentServiceTest(
      OrderFulfillmentService orderService,
      OutboxEventRepository outboxRepository
  ) {
    this.orderService = orderService;
    this.outboxRepository = outboxRepository;
  }

  @Test
  @DisplayName("무선 개통 및 당일 취소 보상 Saga 시 자원 회수와 Outbox 이벤트 발행이 원자적으로 처리된다")
  void createAndCancelCompletedOrder_releasesResourceAndEmitsCompensationOutbox() {
    when(remoteLookupPort.fetchParty(1L)).thenReturn(new RemoteParty(1L, "김넥서스", "ACTIVE", true));
    when(remoteLookupPort.fetchProduct("5GX-01")).thenReturn(new RemoteProduct(
        "5GX-01", "5GX 플랜", "WIRELESS", new BigDecimal("80000"), "CFS-5G", "RFS-MSISDN", true));
    orderService.registerResource("MSISDN-TEST-01", "MSISDN");

    OrderDetailView created = orderService.createOrder(new CreateOrderCommand(
        "MSA-KEY-1", 1L, "5GX-01", null, null, "WIRELESS", "NEW", null));

    assertThat(created.orderStatus()).isEqualTo("COMPLETED");
    assertThat(orderService.listResources(0, 20).items().get(0).allocStatus()).isEqualTo("ASSIGNED");
    assertThat(outboxRepository.findTop100ByOrderByCreatedAtDesc())
        .extracting("eventType")
        .contains("OrderSnapshotPayload", "ServiceActivatedPayload");

    OrderDetailView cancelled = orderService.cancelCompletedOrder(created.orderNo(), "당일 단순 변심");
    assertThat(cancelled.orderStatus()).isEqualTo("CANCELLED");
    assertThat(cancelled.serviceStatus()).isEqualTo("ROLLED_BACK");
    assertThat(orderService.listResources(0, 20).items().get(0).allocStatus()).isEqualTo("AVAILABLE");
    assertThat(outboxRepository.findTop100ByOrderByCreatedAtDesc())
        .extracting("eventType")
        .contains("OrderCancelledPayload");

    assertThatThrownBy(() -> orderService.cancelCompletedOrder(created.orderNo(), "중복 취소"))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
  }

  @Test
  @DisplayName("유선 선로 검증 실패 시 주문과 Outbox 모두 저장되지 않고 예외를 반환한다")
  void createWiredOrder_rejectsInvalidFeasibilityWithoutGhostOutbox() {
    assertThatThrownBy(() -> orderService.createOrder(new CreateOrderCommand(
        "MSA-KEY-BAD", 1L, "GIGA-1G", null, null, "WIRED", "NEW",
        new WiredOrderSpec("04550", "서울 중구 마른내로 27", LocalDate.now(), "ONT-1", false))))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.WIRED_FEASIBILITY_FAILED);

    assertThat(outboxRepository.findTop100ByOrderByCreatedAtDesc()).isEmpty();
  }
}
