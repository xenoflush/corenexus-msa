package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;

/**
 * Transport abstraction allowing Outbox Relay to dispatch via Kafka or local HTTP event bus.
 */
public interface EventDispatchTransport {

  void dispatch(EventEnvelope envelope);
}
