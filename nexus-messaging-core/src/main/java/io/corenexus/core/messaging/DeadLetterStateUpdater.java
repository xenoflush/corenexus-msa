package io.corenexus.core.messaging;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists DLQ status transitions in an independent transaction so replay failure reasons survive rollbacks.
 */
@Component
@RequiredArgsConstructor
public class DeadLetterStateUpdater {

  private final DeadLetterEventRepository deadLetterRepository;

  @Transactional(propagation = Propagation.REQUIRED)
  public DeadLetterEvent markResolved(Long dlqId) {
    DeadLetterEvent dlq = deadLetterRepository.findById(dlqId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "DLQ 이벤트를 찾을 수 없습니다."));
    dlq.markResolved();
    return deadLetterRepository.save(dlq);
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void markRetriedFailed(Long dlqId, String errorMessage) {
    deadLetterRepository.findById(dlqId).ifPresent(dlq -> {
      dlq.markRetriedFailed(errorMessage);
      deadLetterRepository.save(dlq);
    });
  }
}
