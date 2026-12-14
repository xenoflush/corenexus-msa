package io.corenexus.billing;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.billing.repository.BillingPartyRefRepository;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.PartyUpsertedPayload;
import io.corenexus.core.messaging.EventDispatchTransport;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = {
    EventTopics.PARTY_EVENTS,
    EventTopics.CATALOG_EVENTS,
    EventTopics.ORDER_EVENTS
})
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "nexus.messaging.mode=kafka",
    "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "spring.datasource.url=jdbc:h2:mem:billing_kafka_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
class BillingEmbeddedKafkaTest {

  private final EventDispatchTransport dispatchTransport;
  private final BillingPartyRefRepository partyRefRepository;
  private final ObjectMapper objectMapper;

  BillingEmbeddedKafkaTest(
      EventDispatchTransport dispatchTransport,
      BillingPartyRefRepository partyRefRepository,
      ObjectMapper objectMapper
  ) {
    this.dispatchTransport = dispatchTransport;
    this.partyRefRepository = partyRefRepository;
    this.objectMapper = objectMapper;
  }

  @Test
  @DisplayName("실제 Kafka 모드에서 발행된 PartyUpsertedPayload가 @KafkaListener를 통해 Billing CQRS 스냅샷에 저장된다")
  void kafkaMode_publishesAndConsumesIntoBillingCqrsReadModel() throws Exception {
    String json = objectMapper.writeValueAsString(
        new PartyUpsertedPayload(777L, "카프카고객", "010-****-7777", "ACTIVE"));
    dispatchTransport.dispatch(new EventEnvelope(
        "KAFKA-EVT-777", "PartyUpsertedPayload", "PARTY", "777",
        EventTopics.PARTY_EVENTS, "trace-kafka-1", Instant.now(), json));

    long deadline = System.currentTimeMillis() + Duration.ofSeconds(15).toMillis();
    while (System.currentTimeMillis() < deadline && !partyRefRepository.existsById(777L)) {
      Thread.sleep(200);
    }

    assertThat(partyRefRepository.findById(777L)).isPresent()
        .get()
        .satisfies(ref -> assertThat(ref.getPartyName()).isEqualTo("카프카고객"));
  }
}
