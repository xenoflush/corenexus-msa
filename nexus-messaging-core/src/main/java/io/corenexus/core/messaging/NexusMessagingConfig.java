package io.corenexus.core.messaging;

import io.corenexus.core.migration.NexusMigrationProperties;
import io.corenexus.core.security.NexusSecurityProperties;
import java.util.concurrent.Executor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Enables async Outbox dispatch and scheduled retry sweeps for servlet microservices.
 */
@Configuration
@EnableAsync
@EnableScheduling
@EnableConfigurationProperties({
    NexusMessagingProperties.class,
    NexusSecurityProperties.class,
    NexusMigrationProperties.class
})
public class NexusMessagingConfig {

  @Bean(name = "nexusOutboxExecutor")
  public Executor nexusOutboxExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(2);
    executor.setMaxPoolSize(6);
    executor.setQueueCapacity(200);
    executor.setThreadNamePrefix("nexus-outbox-");
    executor.initialize();
    return executor;
  }
}
