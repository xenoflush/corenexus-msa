package io.corenexus.gateway.web;

import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.ErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Gateway fallback handlers and live MSA topology health probe.
 */
@Slf4j
@RestController
public class GatewaySupportController {

  private final WebClient webClient;
  private final String partyCrmUri;
  private final String catalogUri;
  private final String orderFulfillUri;
  private final String billingUri;

  public GatewaySupportController(
      WebClient.Builder webClientBuilder,
      @Value("${nexus.services.party-crm-uri:http://localhost:8081}") String partyCrmUri,
      @Value("${nexus.services.catalog-uri:http://localhost:8082}") String catalogUri,
      @Value("${nexus.services.order-fulfillment-uri:http://localhost:8083}") String orderFulfillUri,
      @Value("${nexus.services.billing-uri:http://localhost:8084}") String billingUri
  ) {
    this.webClient = webClientBuilder.build();
    this.partyCrmUri = partyCrmUri;
    this.catalogUri = catalogUri;
    this.orderFulfillUri = orderFulfillUri;
    this.billingUri = billingUri;
  }

  @RequestMapping("/fallback/{serviceName}")
  public ResponseEntity<ApiResponse<Void>> fallback(@PathVariable String serviceName) {
    log.warn("Gateway CircuitBreaker fallback triggered - service: {}", serviceName);
    return ResponseEntity
        .status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(ApiResponse.error(
            ErrorCode.SERVICE_UNAVAILABLE.getCode(),
            serviceName + " 서비스가 일시적으로 응답하지 않습니다(CircuitBreaker Fallback)."));
  }

  @GetMapping("/api/v1/msa/topology")
  public Mono<ApiResponse<List<ServiceHealthView>>> topology() {
    List<ServiceSpec> specs = List.of(
        new ServiceSpec("nexus-gateway", 8080, "SELF", "Spring Cloud Gateway · CircuitBreaker · Tracing"),
        new ServiceSpec("nexus-service-party-crm", 8081, partyCrmUri, "Party & Shared · CRM (CQRS)"),
        new ServiceSpec("nexus-service-catalog", 8082, catalogUri, "EPC · Marketing & Offering · Partner"),
        new ServiceSpec("nexus-service-order-fulfillment", 8083, orderFulfillUri, "Product Order(무/유선) · Service · Resource · Fulfilment"),
        new ServiceSpec("nexus-service-billing", 8084, billingUri, "Billing · MyBatis 정산 · Kafka/DLQ Consumer")
    );
    return Flux.fromIterable(specs)
        .flatMapSequential(this::probeHealth)
        .collectList()
        .map(ApiResponse::ok);
  }

  private Mono<ServiceHealthView> probeHealth(ServiceSpec spec) {
    if ("SELF".equals(spec.baseUri())) {
      return Mono.just(new ServiceHealthView(spec.serviceName(), spec.port(), "UP", spec.domains()));
    }
    return webClient.get()
        .uri(spec.baseUri() + "/actuator/health")
        .retrieve()
        .bodyToMono(Map.class)
        .timeout(Duration.ofSeconds(1))
        .map(body -> new ServiceHealthView(
            spec.serviceName(),
            spec.port(),
            String.valueOf(body.getOrDefault("status", "UP")),
            spec.domains()))
        .onErrorReturn(new ServiceHealthView(spec.serviceName(), spec.port(), "DOWN", spec.domains()));
  }

  private record ServiceSpec(String serviceName, int port, String baseUri, String domains) {}

  public record ServiceHealthView(String serviceName, int port, String status, String domains) {}
}
