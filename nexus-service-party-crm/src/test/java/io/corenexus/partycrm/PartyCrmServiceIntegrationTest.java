package io.corenexus.partycrm;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.OrderCancelledPayload;
import io.corenexus.core.event.NexusEvents.OrderSnapshotPayload;
import io.corenexus.core.messaging.IdempotentEventExecutor;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.partycrm.messaging.PartyCrmEventConsumer;
import io.corenexus.partycrm.service.PartyCrmDomainService;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreatePartyCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreateTicketCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.PartyDto;
import io.corenexus.partycrm.service.PartyCrmDomainService.TicketDto;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:partycrm_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
@Transactional
class PartyCrmServiceIntegrationTest {

  private final PartyCrmDomainService service;
  private final OutboxEventRepository outboxRepository;
  private final PartyCrmEventConsumer consumer;
  private final IdempotentEventExecutor idempotentExecutor;
  private final ObjectMapper objectMapper;

  PartyCrmServiceIntegrationTest(
      PartyCrmDomainService service,
      OutboxEventRepository outboxRepository,
      PartyCrmEventConsumer consumer,
      IdempotentEventExecutor idempotentExecutor,
      ObjectMapper objectMapper
  ) {
    this.service = service;
    this.outboxRepository = outboxRepository;
    this.consumer = consumer;
    this.idempotentExecutor = idempotentExecutor;
    this.objectMapper = objectMapper;
  }

  @Test
  @DisplayName("고객 생성 시 Outbox가 적재되고 주문/취소 이벤트를 멱등 수신해 CRM 주문 스냅샷을 갱신한다")
  void partyOutboxAndCrmCqrsOrderReplication_workEndToEnd() throws Exception {
    PartyDto party = service.createParty(
        new CreatePartyCmd("INDIVIDUAL", "김메시징", "910101-1234567", "010-5555-6666"));

    assertThat(party.maskedIdNo()).isEqualTo("910101-1******");
    assertThat(party.maskedPhone()).isEqualTo("010-****-6666");
    assertThat(outboxRepository.findTop100ByOrderByCreatedAtDesc())
        .anySatisfy(e -> assertThat(e.getEventType()).isEqualTo("PartyUpsertedPayload"));

    String snapJson = objectMapper.writeValueAsString(new OrderSnapshotPayload(
        "ORDM-999", party.partyId(), "5GX-01", null, null, "WIRELESS", "COMPLETED"));
    EventEnvelope snapEnv = new EventEnvelope(
        "EVT-ORD-1", "OrderSnapshotPayload", "PRODUCT_ORDER", "ORDM-999",
        EventTopics.ORDER_EVENTS, "tr-1", Instant.now(), snapJson);

    assertThat(idempotentExecutor.executeOnce(snapEnv, consumer.consumerGroup(), consumer::handleEvent)).isTrue();
    assertThat(idempotentExecutor.executeOnce(snapEnv, consumer.consumerGroup(), consumer::handleEvent)).isFalse();

    service.createTicket(new CreateTicketCmd(party.partyId(), "ORDM-999", "INQUIRY", "개통 내역 확인"));
    List<TicketDto> tickets = service.listTickets(party.partyId(), 0, 20).items();
    assertThat(tickets).hasSize(1);
    assertThat(tickets.get(0).relatedOrderStatus()).isEqualTo("COMPLETED");

    String cancelJson = objectMapper.writeValueAsString(new OrderCancelledPayload(
        "ORDM-999", "SO-ORDM-999", party.partyId(), "당일 취소", LocalDate.now()));
    EventEnvelope cancelEnv = new EventEnvelope(
        "EVT-ORD-2", "OrderCancelledPayload", "PRODUCT_ORDER", "ORDM-999",
        EventTopics.ORDER_EVENTS, "tr-2", Instant.now(), cancelJson);
    idempotentExecutor.executeOnce(cancelEnv, consumer.consumerGroup(), consumer::handleEvent);

    assertThat(service.listTickets(party.partyId(), 0, 20).items().get(0).relatedOrderStatus()).isEqualTo("CANCELLED");
  }
}
