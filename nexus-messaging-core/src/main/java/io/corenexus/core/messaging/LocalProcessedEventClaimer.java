package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Striped-lock + DB ledger claimer guaranteeing zero TOCTOU races on H2 local/test profiles.
 */
@Component
@Profile("!docker")
@RequiredArgsConstructor
public class LocalProcessedEventClaimer implements ProcessedEventClaimer {

  private static final int STRIPE_COUNT = 256;

  private final ProcessedEventRepository processedEventRepository;
  private final ObjectProvider<PlatformTransactionManager> transactionManagerProvider;
  private final ReentrantLock[] stripes = initStripes();

  private static ReentrantLock[] initStripes() {
    ReentrantLock[] locks = new ReentrantLock[STRIPE_COUNT];
    for (int i = 0; i < STRIPE_COUNT; i++) {
      locks[i] = new ReentrantLock();
    }
    return locks;
  }

  @Override
  public boolean executeAtomically(EventEnvelope envelope, String consumerGroup, Consumer<EventEnvelope> handler) {
    ReentrantLock lock = stripes[Math.floorMod(envelope.eventId().hashCode(), STRIPE_COUNT)];
    lock.lock();
    try {
      PlatformTransactionManager txManager = transactionManagerProvider.getIfAvailable();
      if (txManager == null) {
        return runInCurrentScope(envelope, consumerGroup, handler);
      }
      TransactionTemplate template = new TransactionTemplate(txManager);
      template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
      Boolean result = template.execute(status -> runInCurrentScope(envelope, consumerGroup, handler));
      return Boolean.TRUE.equals(result);
    } finally {
      lock.unlock();
    }
  }

  private boolean runInCurrentScope(
      EventEnvelope envelope,
      String consumerGroup,
      Consumer<EventEnvelope> handler
  ) {
    if (processedEventRepository.existsById(envelope.eventId())) {
      return false;
    }
    handler.accept(envelope);
    processedEventRepository.saveAndFlush(new ProcessedEvent(
        envelope.eventId(),
        consumerGroup,
        envelope.eventType()
    ));
    return true;
  }
}
