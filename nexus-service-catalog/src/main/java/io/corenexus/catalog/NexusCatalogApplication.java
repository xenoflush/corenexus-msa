package io.corenexus.catalog;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Bounded-Context Microservice owning EPC, Marketing & Offering, and Partner Policy.
 */
@SpringBootApplication(scanBasePackages = {"io.corenexus.catalog", "io.corenexus.core"})
@EntityScan(basePackages = {"io.corenexus.catalog", "io.corenexus.core"})
@EnableJpaRepositories(basePackages = {"io.corenexus.catalog", "io.corenexus.core"})
public class NexusCatalogApplication {

  public static void main(String[] args) {
    SpringApplication.run(NexusCatalogApplication.class, args);
  }
}
