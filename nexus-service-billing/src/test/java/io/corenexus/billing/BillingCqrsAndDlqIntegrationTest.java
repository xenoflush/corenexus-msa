package io.corenexus.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.billing.mapper.BillingSettlementMapper.PartnerSettlementRow;
import io.corenexus.billing.messaging.BillingEventConsumer;
import io.corenexus.billing.service.BillingDomainService;
import io.corenexus.billing.service.BillingDomainService.BillingSummaryView;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.OfferingUpsertedPayload;
import io.corenexus.core.event.NexusEvents.OrderCancelledPayload;
import io.corenexus.core.event.NexusEvents.OrderSnapshotPayload;
import io.corenexus.core.event.NexusEvents.PartnerUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartyUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ProductUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ServiceActivatedPayload;
import io.corenexus.core.messaging.DeadLetterEvent;
import io.corenexus.core.messaging.DeadLetterEventRepository;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.security.InternalEventHmacSigner;
import io.corenexus.core.web.MessagingMonitorController;
import io.corenexus.core.web.MessagingMonitorController.DeadLetterSummaryView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:billing_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
@Transactional
class BillingCqrsAndDlqIntegrationTest {

  private final BillingDomainService billingService;
  private final BillingEventConsumer consumer;
  private final IdempotentEventExecutor idempotentExecutor;
  private final DeadLetterEventRepository deadLetterRepository;
  private final MessagingMonitorController monitorController;
  private final ObjectMapper objectMapper;

  BillingCqrsAndDlqIntegrationTest(
      BillingDomainService billingService,
      BillingEventConsumer consumer,
      IdempotentEventExecutor idempotentExecutor,
      DeadLetterEventRepository deadLetterRepository,
      MessagingMonitorController monitorController,
      ObjectMapper objectMapper
  ) {
    this.billingService = billingService;
    this.consumer = consumer;
    this.idempotentExecutor = idempotentExecutor;
    this.deadLetterRepository = deadLetterRepository;
    this.monitorController = monitorController;
    this.objectMapper = objectMapper;
  }

  @Test
  @DisplayName("CQRS 스냅샷 동기화, 멱등 과금, 당일 취소 음수 조정 전표 및 DLQ Replay 복구가 동작한다")
  void cqrsBillingIdempotencyCancelCreditAndDlqReplay_workEndToEnd() throws Exception {
    LocalDate day1 = LocalDate.of(2026, 11, 1);

    dispatch("EVT-P1", "PartyUpsertedPayload", EventTopics.PARTY_EVENTS, "1",
        new PartyUpsertedPayload(1L, "김빌링", "010-****-1111", "ACTIVE"));
    dispatch("EVT-PROD1", "ProductUpsertedPayload", EventTopics.CATALOG_EVENTS, "5G-P",
        new ProductUpsertedPayload("5G-P", "5G 테스트", "WIRELESS", new BigDecimal("80000"), true));
    dispatch("EVT-OFF1", "OfferingUpsertedPayload", EventTopics.CATALOG_EVENTS, "OFF-25",
        new OfferingUpsertedPayload("OFF-25", "25%할인", "5G-P", new BigDecimal("25.00"),
            day1.minusDays(5), day1.plusDays(30)));
    dispatch("EVT-PTN1", "PartnerUpsertedPayload", EventTopics.CATALOG_EVENTS, "PTN-1",
        new PartnerUpsertedPayload("PTN-1", "강남대리점", "AGENCY", new BigDecimal("10.00")));
    dispatch("EVT-ORD1", "OrderSnapshotPayload", EventTopics.ORDER_EVENTS, "ORD-1",
        new OrderSnapshotPayload("ORD-1", 1L, "5G-P", "OFF-25", "PTN-1", "WIRELESS", "COMPLETED"));

    // Duplicate delivery of ServiceActivatedPayload with same eventId produces only 1 charge
    ServiceActivatedPayload actPayload = new ServiceActivatedPayload(
        "ORD-1", "SO-ORD-1", 1L, "5G-P", "OFF-25", "PTN-1", day1);
    EventEnvelope actEnv = envelope("EVT-ACT-1", "ServiceActivatedPayload", EventTopics.ORDER_EVENTS, "ORD-1", actPayload);
    assertThat(idempotentExecutor.executeOnce(actEnv, consumer.consumerGroup(), consumer::handleEvent)).isTrue();
    assertThat(idempotentExecutor.executeOnce(actEnv, consumer.consumerGroup(), consumer::handleEvent)).isFalse();

    List<BillingSummaryView> afterInitial = billingService.listBillingDetails(null, 0, 20).items();
    assertThat(afterInitial).hasSize(1);
    assertThat(afterInitial.get(0).proratedAmount()).isEqualByComparingTo("60000");
    assertThat(afterInitial.get(0).partnerCommission()).isEqualByComparingTo("6000");

    // Cancel compensation Saga creates negative credit and nets Partner settlement to 0
    dispatch("EVT-CAN-1", "OrderCancelledPayload", EventTopics.ORDER_EVENTS, "ORD-1",
        new OrderCancelledPayload("ORD-1", "SO-ORD-1", 1L, "당일 취소", day1));

    assertThat(billingService.listBillingDetails(null, 0, 20).items()).hasSize(2);
    List<PartnerSettlementRow> settlements = billingService.listPartnerSettlements(null, 0, 20).items();
    assertThat(settlements).hasSize(1);
    assertThat(settlements.get(0).totalProratedRevenue()).isEqualByComparingTo("0");
    assertThat(settlements.get(0).totalCommissionAmount()).isEqualByComparingTo("0");

    // Simulate DLQ when product snapshot is missing, then sync snapshot and recover via Replay
    EventEnvelope missingProdEnv = envelope("EVT-MISS-1", "ServiceActivatedPayload", EventTopics.ORDER_EVENTS, "ORD-2",
        new ServiceActivatedPayload("ORD-2", "SO-ORD-2", 1L, "LATE-PROD", null, "PTN-1", day1));
    MockHttpServletRequest signedReq = new MockHttpServletRequest();
    signedReq.addHeader(InternalEventHmacSigner.HEADER_EVENT_ID, missingProdEnv.eventId());
    signedReq.addHeader(InternalEventHmacSigner.HEADER_TOPIC, missingProdEnv.topicName());
    assertThatThrownBy(() -> monitorController.receiveInternalEvent(missingProdEnv, signedReq))
        .isInstanceOf(IllegalStateException.class);

    List<DeadLetterEvent> dlqs = deadLetterRepository.findTop100ByOrderByCreatedAtDesc();
    assertThat(dlqs).hasSize(1);
    assertThat(dlqs.get(0).getDlqStatus()).isEqualTo("OPEN");

    dispatch("EVT-LATE-PROD", "ProductUpsertedPayload", EventTopics.CATALOG_EVENTS, "LATE-PROD",
        new ProductUpsertedPayload("LATE-PROD", "지연동기화상품", "WIRELESS", new BigDecimal("50000"), true));
    dispatch("EVT-ORD2", "OrderSnapshotPayload", EventTopics.ORDER_EVENTS, "ORD-2",
        new OrderSnapshotPayload("ORD-2", 1L, "LATE-PROD", null, "PTN-1", "WIRELESS", "COMPLETED"));

    DeadLetterSummaryView resolved = monitorController.replayDeadLetter(dlqs.get(0).getDlqId()).data();
    assertThat(resolved.dlqStatus()).isEqualTo("RESOLVED");
    assertThat(billingService.listBillingDetails(null, 0, 20).items()).hasSize(3);
  }

  private void dispatch(String eventId, String eventType, String topic, String key, Object payload) throws Exception {
    EventEnvelope env = envelope(eventId, eventType, topic, key, payload);
    idempotentExecutor.executeOnce(env, consumer.consumerGroup(), consumer::handleEvent);
  }

  private EventEnvelope envelope(String eventId, String eventType, String topic, String key, Object payload)
      throws Exception {
    return new EventEnvelope(
        eventId, eventType, "TEST", key, topic, "trace-1", Instant.now(),
        objectMapper.writeValueAsString(payload));
  }
}
