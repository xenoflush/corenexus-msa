package io.corenexus.core.migration;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Strangler Fig migration properties controlling coexistence with legacy BSS platform.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "nexus.migration")
public class NexusMigrationProperties {

  private String cutoverMode = "NEXUS_PRIMARY";
  private boolean shadowMirrorEnabled = false;
}
