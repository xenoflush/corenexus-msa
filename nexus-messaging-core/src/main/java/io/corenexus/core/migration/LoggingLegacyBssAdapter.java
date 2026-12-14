package io.corenexus.core.migration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/**
 * Default shadow/audit logger implementation active until external 레거시 BSS MQ/RPC connector is attached.
 */
@Slf4j
@Component
@ConditionalOnMissingBean(name = "externalBssSyncAdapter")
@RequiredArgsConstructor
public class LoggingLegacyBssAdapter implements LegacyBssSyncPort {

  private final NexusMigrationProperties migrationProperties;

  @Override
  public void mirrorOrderToBss(String orderNo, String orderType, String orderStatus) {
    if (migrationProperties.isShadowMirrorEnabled()
        || !"NEXUS_PRIMARY".equalsIgnoreCase(migrationProperties.getCutoverMode())) {
      log.info("레거시 BSS 병행 전환 미러링 - cutoverMode: {}, orderNo: {}, type: {}, status: {}",
          migrationProperties.getCutoverMode(), orderNo, orderType, orderStatus);
    }
  }
}
