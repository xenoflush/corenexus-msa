package io.corenexus.core.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.tracing.Tracer;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists events into outbox_event inside the caller's DB transaction and triggers post-commit relay.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

  private final OutboxEventRepository outboxRepository;
  private final ObjectMapper objectMapper;
  private final ApplicationEventPublisher applicationEventPublisher;
  private final ObjectProvider<Tracer> tracerProvider;

  @Transactional(propagation = Propagation.MANDATORY)
  public OutboxEvent publish(
      String aggregateType,
      String aggregateId,
      String topicName,
      Object payloadObject
  ) {
    String eventId = UUID.randomUUID().toString();
    String eventType = payloadObject.getClass().getSimpleName();
    String payloadJson = serialize(payloadObject);
    String traceId = resolveTraceId();

    OutboxEvent outbox = outboxRepository.save(new OutboxEvent(
        eventId,
        aggregateType,
        aggregateId,
        topicName,
        eventType,
        payloadJson,
        traceId
    ));
    applicationEventPublisher.publishEvent(new OutboxCommittedTrigger(eventId));
    log.debug("Outbox 적재 완료 - eventId: {}, eventType: {}, aggregateId: {}",
        eventId, eventType, aggregateId);
    return outbox;
  }

  private String serialize(Object payloadObject) {
    try {
      return objectMapper.writeValueAsString(payloadObject);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("Outbox 페이로드 직렬화 실패", ex);
    }
  }

  private String resolveTraceId() {
    Tracer tracer = tracerProvider.getIfAvailable();
    if (tracer != null && tracer.currentSpan() != null) {
      return tracer.currentSpan().context().traceId();
    }
    return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
  }

  public record OutboxCommittedTrigger(String eventId) {}
}
