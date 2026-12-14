package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import java.time.ZoneOffset;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared consumer guard ensuring each eventId is claimed atomically and processed at most once per service.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IdempotentEventExecutor {

  private final ProcessedEventClaimer processedEventClaimer;
  private final DeadLetterEventRepository deadLetterRepository;
  private final DeadLetterStateUpdater dlqStateUpdater;

  public boolean executeOnce(
      EventEnvelope envelope,
      String consumerGroup,
      Consumer<EventEnvelope> handler
  ) {
    boolean executed = processedEventClaimer.executeAtomically(envelope, consumerGroup, handler);
    if (!executed) {
      log.info("중복 이벤트 스킵(원자적 멱등 보장) - eventId: {}, consumerGroup: {}",
          envelope.eventId(), consumerGroup);
    }
    return executed;
  }

  @Transactional
  public void recordDeadLetter(EventEnvelope envelope, String errorMessage) {
    if (deadLetterRepository.existsByOriginalEventIdAndDlqStatus(envelope.eventId(), "OPEN")) {
      return;
    }
    deadLetterRepository.save(new DeadLetterEvent(
        envelope.eventId(),
        envelope.topicName(),
        envelope.aggregateId(),
        envelope.eventType(),
        envelope.payloadJson(),
        sanitizeMessage(errorMessage)
    ));
    log.error("DLQ 이벤트 적재 - eventId: {}, eventType: {}, reason: {}",
        envelope.eventId(), envelope.eventType(), sanitizeMessage(errorMessage));
  }

  public DeadLetterEvent replayDeadLetter(Long dlqId, Consumer<EventEnvelope> handler, String consumerGroup) {
    DeadLetterEvent dlq = deadLetterRepository.findById(dlqId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "DLQ 이벤트를 찾을 수 없습니다."));
    if ("RESOLVED".equals(dlq.getDlqStatus())) {
      return dlq;
    }
    EventEnvelope envelope = new EventEnvelope(
        dlq.getOriginalEventId(),
        dlq.getEventType(),
        "DLQ_REPLAY",
        dlq.getPartitionKey(),
        dlq.getTopicName(),
        "dlq-replay-" + dlqId,
        dlq.getCreatedAt().toInstant(ZoneOffset.UTC),
        dlq.getPayloadJson()
    );
    try {
      executeOnce(envelope, consumerGroup, handler);
      DeadLetterEvent resolved = dlqStateUpdater.markResolved(dlqId);
      log.info("DLQ 재처리 성공 - dlqId: {}, originalEventId: {}", dlqId, dlq.getOriginalEventId());
      return resolved;
    } catch (Exception ex) {
      String sanitized = sanitizeMessage(ex.getMessage());
      dlqStateUpdater.markRetriedFailed(dlqId, sanitized);
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "DLQ 재처리 실패: " + sanitized);
    }
  }

  private String sanitizeMessage(String raw) {
    if (raw == null || raw.isBlank()) {
      return "알 수 없는 오류";
    }
    String clean = raw.replace('\n', ' ').replace('\r', ' ').trim();
    return clean.length() > 300 ? clean.substring(0, 300) : clean;
  }
}
