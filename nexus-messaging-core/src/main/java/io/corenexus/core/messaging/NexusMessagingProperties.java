package io.corenexus.core.messaging;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties governing Dual-Mode Outbox dispatch (local HTTP bus vs Apache Kafka).
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "nexus.messaging")
public class NexusMessagingProperties {

  private String mode = "local";
  private int maxRetries = 3;
  private Map<String, List<String>> localSubscribers = new HashMap<>();
}
