package io.corenexus.partycrm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Bounded-Context Microservice owning Party & Shared Biz. Service and CRM with CQRS Order Read Model.
 */
@SpringBootApplication(scanBasePackages = {"io.corenexus.partycrm", "io.corenexus.core"})
@EntityScan(basePackages = {"io.corenexus.partycrm", "io.corenexus.core"})
@EnableJpaRepositories(basePackages = {"io.corenexus.partycrm", "io.corenexus.core"})
public class NexusPartyCrmApplication {

  public static void main(String[] args) {
    SpringApplication.run(NexusPartyCrmApplication.class, args);
  }
}
