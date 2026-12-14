package io.corenexus.orderfulfill;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Bounded-Context Microservice owning Product Order (Wireless/Wired), Service Order, Resource Order & Fulfilment.
 */
@SpringBootApplication(scanBasePackages = {"io.corenexus.orderfulfill", "io.corenexus.core"})
@EntityScan(basePackages = {"io.corenexus.orderfulfill", "io.corenexus.core"})
@EnableJpaRepositories(basePackages = {"io.corenexus.orderfulfill", "io.corenexus.core"})
public class NexusOrderFulfillmentApplication {

  public static void main(String[] args) {
    SpringApplication.run(NexusOrderFulfillmentApplication.class, args);
  }
}
