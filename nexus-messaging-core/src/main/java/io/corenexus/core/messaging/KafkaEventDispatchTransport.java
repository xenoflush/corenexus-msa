package io.corenexus.core.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.security.InternalEventHmacSigner;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Kafka-mode transport publishing Outbox envelopes keyed by aggregateId with HMAC integrity headers.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "nexus.messaging.mode", havingValue = "kafka")
public class KafkaEventDispatchTransport implements EventDispatchTransport {

  private final KafkaTemplate<String, String> kafkaTemplate;
  private final ObjectMapper objectMapper;
  private final InternalEventHmacSigner hmacSigner;

  @Override
  public void dispatch(EventEnvelope envelope) {
    try {
      String json = objectMapper.writeValueAsString(envelope);
      byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
      long epochSeconds = Instant.now().getEpochSecond();
      String signature = hmacSigner.sign(epochSeconds, envelope.eventId(), envelope.topicName(), jsonBytes);

      ProducerRecord<String, String> record =
          new ProducerRecord<>(envelope.topicName(), envelope.aggregateId(), json);
      record.headers().add(InternalEventHmacSigner.HEADER_EVENT_ID, envelope.eventId().getBytes(StandardCharsets.UTF_8));
      record.headers().add("X-Event-Type", envelope.eventType().getBytes(StandardCharsets.UTF_8));
      record.headers().add(InternalEventHmacSigner.HEADER_TIMESTAMP,
          String.valueOf(epochSeconds).getBytes(StandardCharsets.UTF_8));
      record.headers().add(InternalEventHmacSigner.HEADER_SIGNATURE, signature.getBytes(StandardCharsets.UTF_8));
      if (envelope.traceId() != null) {
        record.headers().add("X-Trace-Id", envelope.traceId().getBytes(StandardCharsets.UTF_8));
      }
      kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);
      log.info("Kafka 이벤트 발행 완료 - topic: {}, key: {}, eventType: {}, eventId: {}",
          envelope.topicName(), envelope.aggregateId(), envelope.eventType(), envelope.eventId());
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("이벤트 직렬화 실패", ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Kafka 발행 중 스레드 인터럽트 발생", ex);
    } catch (Exception ex) {
      throw new IllegalStateException("Kafka 발행 실패: " + ex.getMessage(), ex);
    }
  }
}
