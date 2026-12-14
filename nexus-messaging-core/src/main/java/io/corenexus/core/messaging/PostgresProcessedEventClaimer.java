package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;
import java.time.LocalDateTime;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Multi-pod PostgreSQL claimer using atomic ON CONFLICT DO NOTHING insertion before domain execution.
 */
@Component
@Profile("docker")
@RequiredArgsConstructor
public class PostgresProcessedEventClaimer implements ProcessedEventClaimer {

  private final ProcessedEventRepository processedEventRepository;

  @Override
  @Transactional
  public boolean executeAtomically(EventEnvelope envelope, String consumerGroup, Consumer<EventEnvelope> handler) {
    int inserted = processedEventRepository.tryInsertOnConflictIgnore(
        envelope.eventId(),
        consumerGroup,
        envelope.eventType(),
        LocalDateTime.now()
    );
    if (inserted == 0) {
      return false;
    }
    handler.accept(envelope);
    return true;
  }
}
