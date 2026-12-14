package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;
import java.util.function.Consumer;

/**
 * Profile-specific atomic idempotency claimer preventing TOCTOU duplicate event execution.
 */
public interface ProcessedEventClaimer {

  boolean executeAtomically(EventEnvelope envelope, String consumerGroup, Consumer<EventEnvelope> handler);
}
