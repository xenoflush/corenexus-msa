package io.corenexus.billing;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * Bounded-Context Microservice owning Billing, CQRS Reference Projections, MyBatis Settlement, and DLQ Recovery.
 */
@SpringBootApplication(scanBasePackages = {"io.corenexus.billing", "io.corenexus.core"})
@EntityScan(basePackages = {"io.corenexus.billing", "io.corenexus.core"})
@EnableJpaRepositories(basePackages = {"io.corenexus.billing", "io.corenexus.core"})
@MapperScan(basePackages = "io.corenexus.billing.mapper", annotationClass = Mapper.class)
public class NexusBillingApplication {

  public static void main(String[] args) {
    SpringApplication.run(NexusBillingApplication.class, args);
  }
}
