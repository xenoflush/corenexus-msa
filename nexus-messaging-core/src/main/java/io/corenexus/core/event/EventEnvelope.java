package io.corenexus.core.event;

import java.time.Instant;

/**
 * Standard event envelope carried across Outbox, Kafka, and HTTP event bus.
 */
public record EventEnvelope(
    String eventId,
    String eventType,
    String aggregateType,
    String aggregateId,
    String topicName,
    String traceId,
    Instant occurredAt,
    String payloadJson
) {}
