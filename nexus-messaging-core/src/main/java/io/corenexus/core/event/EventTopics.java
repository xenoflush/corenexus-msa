package io.corenexus.core.event;

/**
 * Canonical Kafka topic and local bus channel names across CoreNexus MSA.
 */
public final class EventTopics {

  public static final String PARTY_EVENTS = "nexus.party.events";
  public static final String CATALOG_EVENTS = "nexus.catalog.events";
  public static final String ORDER_EVENTS = "nexus.order.events";
  public static final String USAGE_EVENTS = "nexus.usage.events";
  public static final String MIGRATION_EVENTS = "nexus.migration.legacy.events";
  public static final String BILLING_DLQ = "nexus.billing.dlq";

  private EventTopics() {}
}
