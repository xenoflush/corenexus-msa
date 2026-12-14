package io.corenexus.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Cloud Gateway entrypoint providing unified routing, CircuitBreaker fallback, and tracing.
 */
@SpringBootApplication
public class NexusGatewayApplication {

  public static void main(String[] args) {
    SpringApplication.run(NexusGatewayApplication.class, args);
  }
}
