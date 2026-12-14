package io.corenexus.core.messaging;

import io.corenexus.core.event.EventEnvelope;

/**
 * Implemented by microservices that subscribe to domain events via local HTTP or Kafka DLQ replay.
 */
public interface InternalEventHandler {

  String consumerGroup();

  void handleEvent(EventEnvelope envelope);
}
