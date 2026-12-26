package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.security.InternalEventHmacSigner;
import io.corenexus.core.security.NexusSecurityProperties;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.stereotype.Component;

/**
 * Verifies HMAC-SHA256 signatures and header-body bindings on consumed Kafka event records.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaEventSignatureVerifier {

  private final InternalEventHmacSigner hmacSigner;
  private final NexusSecurityProperties securityProperties;

  public void verifyOrThrow(ConsumerRecord<String, String> record, EventEnvelope envelope) {
    if (!securityProperties.isKafkaHmacRequired()) {
      return;
    }
    String timestamp = headerValue(record, InternalEventHmacSigner.HEADER_TIMESTAMP);
    String eventId = headerValue(record, InternalEventHmacSigner.HEADER_EVENT_ID);
    String signature = headerValue(record, InternalEventHmacSigner.HEADER_SIGNATURE);
    byte[] payloadBytes = record.value() == null
        ? new byte[0]
        : record.value().getBytes(StandardCharsets.UTF_8);

    if (!hmacSigner.verify(timestamp, eventId, record.topic(), signature, payloadBytes)) {
      log.warn("Kafka 이벤트 HMAC 검증 실패 - topic: {}, headerEventId: {}", record.topic(), eventId);
      throw new SecurityException("Kafka 이벤트 HMAC 서명 검증에 실패했습니다.");
    }
    if (!eventId.equals(envelope.eventId()) || !record.topic().equals(envelope.topicName())) {
      log.warn("Kafka 이벤트 헤더-본문 불일치 - topic: {}, envelopeTopic: {}, headerEventId: {}, envelopeEventId: {}",
          record.topic(), envelope.topicName(), eventId, envelope.eventId());
      throw new SecurityException("Kafka 이벤트 헤더와 본문 식별자가 일치하지 않습니다.");
    }
  }

  private String headerValue(ConsumerRecord<String, String> record, String headerName) {
    Header header = record.headers().lastHeader(headerName);
    if (header == null || header.value() == null) {
      return null;
    }
    return new String(header.value(), StandardCharsets.UTF_8);
  }
}
