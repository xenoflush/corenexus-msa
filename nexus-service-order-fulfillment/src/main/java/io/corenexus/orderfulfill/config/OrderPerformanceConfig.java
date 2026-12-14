package io.corenexus.orderfulfill.config;

import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Bounded async executor propagating MDC trace and security contexts for parallel remote validations.
 */
@Configuration
public class OrderPerformanceConfig {

  @Bean(name = "remoteValidationExecutor")
  public Executor remoteValidationExecutor() {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setCorePoolSize(8);
    executor.setMaxPoolSize(24);
    executor.setQueueCapacity(100);
    executor.setThreadNamePrefix("nexus-remote-val-");
    executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
    executor.setTaskDecorator(contextPropagatingDecorator());
    executor.initialize();
    return executor;
  }

  private TaskDecorator contextPropagatingDecorator() {
    return runnable -> {
      Map<String, String> mdcSnapshot = MDC.getCopyOfContextMap();
      SecurityContext securityContext = SecurityContextHolder.getContext();
      return () -> {
        Map<String, String> previousMdc = MDC.getCopyOfContextMap();
        SecurityContext previousSecurity = SecurityContextHolder.getContext();
        try {
          if (mdcSnapshot != null) {
            MDC.setContextMap(mdcSnapshot);
          } else {
            MDC.clear();
          }
          SecurityContextHolder.setContext(securityContext);
          runnable.run();
        } finally {
          if (previousMdc != null) {
            MDC.setContextMap(previousMdc);
          } else {
            MDC.clear();
          }
          SecurityContextHolder.setContext(previousSecurity);
        }
      };
    };
  }
}
