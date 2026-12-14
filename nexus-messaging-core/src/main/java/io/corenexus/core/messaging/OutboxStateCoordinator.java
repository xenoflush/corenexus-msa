package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Isolates short REQUIRES_NEW DB transactions for Outbox claiming and status updates away from network I/O.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxStateCoordinator {

  private static final long STALE_CLAIM_SECONDS = 30L;

  private final OutboxEventRepository outboxRepository;
  private final DeadLetterEventRepository deadLetterRepository;
  private final NexusMessagingProperties properties;

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public Optional<EventEnvelope> claimForProcessing(String eventId, String lockedBy) {
    LocalDateTime now = LocalDateTime.now();
    LocalDateTime staleBefore = now.minusSeconds(STALE_CLAIM_SECONDS);
    int claimed = outboxRepository.claimForProcessing(eventId, lockedBy, now, staleBefore);
    if (claimed == 0) {
      return Optional.empty();
    }
    OutboxEvent outbox = outboxRepository.findById(eventId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Outbox 이벤트를 찾을 수 없습니다."));
    return Optional.of(new EventEnvelope(
        outbox.getEventId(),
        outbox.getEventType(),
        outbox.getAggregateType(),
        outbox.getAggregateId(),
        outbox.getTopicName(),
        outbox.getTraceId(),
        outbox.getCreatedAt().toInstant(ZoneOffset.UTC),
        outbox.getPayloadJson()
    ));
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public OutboxEvent markPublished(String eventId) {
    OutboxEvent outbox = outboxRepository.findById(eventId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Outbox 이벤트를 찾을 수 없습니다."));
    outbox.markPublished();
    return outboxRepository.save(outbox);
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public OutboxEvent recordFailureAndDeadLetter(String eventId, String sanitizedError) {
    OutboxEvent outbox = outboxRepository.findById(eventId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Outbox 이벤트를 찾을 수 없습니다."));
    outbox.recordFailure(sanitizedError, properties.getMaxRetries());
    log.warn("Outbox 발행 실패 - eventId: {}, retry: {}, status: {}, reason: {}",
        outbox.getEventId(), outbox.getRetryCount(), outbox.getOutboxStatus(), sanitizedError);
    if ("DEAD_LETTER".equals(outbox.getOutboxStatus())
        && !deadLetterRepository.existsByOriginalEventIdAndDlqStatus(outbox.getEventId(), "OPEN")) {
      deadLetterRepository.save(new DeadLetterEvent(
          outbox.getEventId(),
          outbox.getTopicName(),
          outbox.getAggregateId(),
          outbox.getEventType(),
          outbox.getPayloadJson(),
          sanitizedError
      ));
    }
    return outboxRepository.save(outbox);
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void resetForReplay(String eventId) {
    OutboxEvent outbox = outboxRepository.findById(eventId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Outbox 이벤트를 찾을 수 없습니다."));
    outbox.resetForReplay();
    outboxRepository.saveAndFlush(outbox);
  }
}
