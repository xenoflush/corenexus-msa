package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxPublisher.OutboxCommittedTrigger;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Relays claimed Outbox events outside DB transactions and moves exhausted failures to DLQ.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxRelayService {

  private static final int BATCH_LIMIT = 50;
  private static final long STALE_CLAIM_SECONDS = 30L;

  private final OutboxEventRepository outboxRepository;
  private final OutboxStateCoordinator stateCoordinator;
  private final EventDispatchTransport dispatchTransport;
  private final String instanceId = "relay-" + UUID.randomUUID().toString().substring(0, 8);

  @Async("nexusOutboxExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onOutboxCommitted(OutboxCommittedTrigger trigger) {
    dispatchSingleById(trigger.eventId());
  }

  @Scheduled(fixedDelayString = "${nexus.messaging.relay-interval-ms:4000}")
  public void relayPendingEvents() {
    List<String> claimableIds = outboxRepository.findClaimableEventIds(
        LocalDateTime.now().minusSeconds(STALE_CLAIM_SECONDS),
        PageRequest.of(0, BATCH_LIMIT));
    for (String eventId : claimableIds) {
      dispatchSingleById(eventId);
    }
  }

  public OutboxEvent dispatchSingleById(String eventId) {
    Optional<EventEnvelope> claimed = stateCoordinator.claimForProcessing(eventId, instanceId);
    if (claimed.isEmpty()) {
      return outboxRepository.findById(eventId)
          .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Outbox 이벤트를 찾을 수 없습니다."));
    }

    try {
      dispatchTransport.dispatch(claimed.get());
      return stateCoordinator.markPublished(eventId);
    } catch (Exception ex) {
      return stateCoordinator.recordFailureAndDeadLetter(eventId, sanitizeError(ex.getMessage()));
    }
  }

  public OutboxEvent replayOutboxEvent(String eventId) {
    stateCoordinator.resetForReplay(eventId);
    return dispatchSingleById(eventId);
  }

  private String sanitizeError(String raw) {
    if (raw == null || raw.isBlank()) {
      return "이벤트 전송 실패";
    }
    String singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim();
    return singleLine.length() > 300 ? singleLine.substring(0, 300) : singleLine;
  }
}
