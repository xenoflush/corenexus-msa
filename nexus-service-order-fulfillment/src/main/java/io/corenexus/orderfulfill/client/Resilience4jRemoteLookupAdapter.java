package io.corenexus.orderfulfill.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.security.NexusJwtTokenProvider;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Resilience4j CircuitBreaker + Bulkhead protected RestClient adapter with event-invalidated Caffeine cache.
 */
@Slf4j
@Component
public class Resilience4jRemoteLookupAdapter implements RemoteLookupPort {

  private final RestClient partyClient;
  private final RestClient catalogClient;
  private final ObjectMapper objectMapper;
  private final NexusJwtTokenProvider tokenProvider;
  private final Cache<String, RemoteProduct> productFreshCache = Caffeine.newBuilder()
      .maximumSize(1000)
      .expireAfterWrite(Duration.ofSeconds(60))
      .build();
  private final Cache<String, RemoteProduct> productStaleFallbackCache = Caffeine.newBuilder()
      .maximumSize(1000)
      .expireAfterWrite(Duration.ofMinutes(10))
      .build();

  public Resilience4jRemoteLookupAdapter(
      ObjectMapper objectMapper,
      NexusJwtTokenProvider tokenProvider,
      @Value("${nexus.services.party-crm-uri:http://localhost:8081}") String partyCrmUri,
      @Value("${nexus.services.catalog-uri:http://localhost:8082}") String catalogUri
  ) {
    this.objectMapper = objectMapper;
    this.tokenProvider = tokenProvider;
    HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .executor(Executors.newFixedThreadPool(8))
        .build();
    JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
    requestFactory.setReadTimeout(Duration.ofSeconds(3));
    this.partyClient = RestClient.builder()
        .baseUrl(partyCrmUri)
        .requestFactory(requestFactory)
        .build();
    this.catalogClient = RestClient.builder()
        .baseUrl(catalogUri)
        .requestFactory(requestFactory)
        .build();
  }

  @Override
  @Bulkhead(name = "partyClient", fallbackMethod = "fallbackParty")
  @CircuitBreaker(name = "partyClient", fallbackMethod = "fallbackParty")
  public RemoteParty fetchParty(Long partyId) {
    JsonNode root = executeGet(partyClient, "/api/v1/parties/{id}", partyId);
    JsonNode data = root.path("data");
    return new RemoteParty(
        data.path("partyId").asLong(),
        data.path("partyName").asText(),
        data.path("status").asText(),
        data.path("active").asBoolean()
    );
  }

  @Override
  @Bulkhead(name = "catalogClient", fallbackMethod = "fallbackProduct")
  @CircuitBreaker(name = "catalogClient", fallbackMethod = "fallbackProduct")
  public RemoteProduct fetchProduct(String productCode) {
    RemoteProduct cached = productFreshCache.getIfPresent(productCode);
    if (cached != null) {
      return cached;
    }
    JsonNode root = executeGet(catalogClient, "/api/v1/epc/products/{code}", productCode);
    JsonNode data = root.path("data");
    List<RemoteProductComponent> components = new ArrayList<>();
    JsonNode compNode = data.path("components");
    if (compNode.isArray()) {
      for (JsonNode c : compNode) {
        components.add(new RemoteProductComponent(
            c.path("componentProductCode").asText(),
            c.path("componentProductName").asText(),
            c.path("lineType").asText(),
            c.path("cfsSpecCode").asText(),
            c.path("rfsSpecCode").asText(),
            c.path("sortOrder").asInt(1),
            c.path("required").asBoolean(true)
        ));
      }
    }

    RemoteProduct product = new RemoteProduct(
        data.path("productCode").asText(),
        data.path("productName").asText(),
        data.path("lineType").asText(),
        new BigDecimal(data.path("monthlyFee").asText("0")),
        data.path("cfsSpecCode").asText(),
        data.path("rfsSpecCode").asText(),
        data.path("active").asBoolean(),
        data.path("entityBrand").asText("MOBILE_BRAND"),
        data.path("pricingModel").asText("FLAT"),
        new BigDecimal(data.path("unitPrice").asText("0")),
        data.path("lifecycleStatus").asText("PUBLISHED"),
        List.copyOf(components)
    );
    productFreshCache.put(productCode, product);
    productStaleFallbackCache.put(productCode, product);
    return product;
  }

  @Override
  @Bulkhead(name = "catalogClient", fallbackMethod = "fallbackVerifyOffering")
  @CircuitBreaker(name = "catalogClient", fallbackMethod = "fallbackVerifyOffering")
  public void verifyOffering(String offeringCode, String productCode) {
    executeGet(
        catalogClient,
        "/api/v1/offerings/{code}/evaluate?productCode={productCode}",
        offeringCode,
        productCode);
  }

  @Override
  @Bulkhead(name = "catalogClient", fallbackMethod = "fallbackVerifyPartner")
  @CircuitBreaker(name = "catalogClient", fallbackMethod = "fallbackVerifyPartner")
  public void verifyPartner(String partnerCode) {
    executeGet(catalogClient, "/api/v1/partners/{code}", partnerCode);
  }

  public long estimatedProductCacheSize() {
    return productFreshCache.estimatedSize();
  }

  public void invalidateProductCache() {
    productFreshCache.invalidateAll();
  }

  @Override
  public void invalidateProductCache(String productCode) {
    if (productCode != null && !productCode.isBlank()) {
      productFreshCache.invalidate(productCode);
      productStaleFallbackCache.invalidate(productCode);
    }
  }

  protected RemoteParty fallbackParty(Long partyId, Throwable ex) {
    if (ex instanceof BusinessException be) {
      throw be;
    }
    log.error("Party-CRM CircuitBreaker 폴백 발동 - partyId: {}, cause: {}", partyId, ex.getMessage());
    throw new BusinessException(
        ErrorCode.SERVICE_UNAVAILABLE,
        "고객(Party-CRM) 서비스 일시 장애로 고객 검증을 수행할 수 없습니다.");
  }

  protected RemoteProduct fallbackProduct(String productCode, Throwable ex) {
    if (ex instanceof BusinessException be) {
      throw be;
    }
    RemoteProduct cached = productStaleFallbackCache.getIfPresent(productCode);
    if (cached != null) {
      log.warn("Catalog 장애 감지 - TTL 제한 Stale 로컬 캐시 폴백 반환: productCode: {}", productCode);
      return cached;
    }
    log.error("Catalog CircuitBreaker 폴백 발동 - productCode: {}, cause: {}", productCode, ex.getMessage());
    throw new BusinessException(
        ErrorCode.SERVICE_UNAVAILABLE,
        "상품(Catalog) 서비스 일시 장애로 상품 정보를 조회할 수 없습니다.");
  }

  protected void fallbackVerifyOffering(String offeringCode, String productCode, Throwable ex) {
    if (ex instanceof BusinessException be) {
      throw be;
    }
    throw new BusinessException(
        ErrorCode.SERVICE_UNAVAILABLE,
        "프로모션(Catalog) 서비스 일시 장애로 오퍼링 검증을 수행할 수 없습니다.");
  }

  protected void fallbackVerifyPartner(String partnerCode, Throwable ex) {
    if (ex instanceof BusinessException be) {
      throw be;
    }
    throw new BusinessException(
        ErrorCode.SERVICE_UNAVAILABLE,
        "파트너(Catalog) 서비스 일시 장애로 파트너 정책을 조회할 수 없습니다.");
  }

  private JsonNode executeGet(RestClient client, String uriTemplate, Object... uriVars) {
    String serviceToken = tokenProvider.generateServiceToken("nexus-service-order-fulfillment");
    return client.get()
        .uri(uriTemplate, uriVars)
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken)
        .retrieve()
        .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
          String msg = "외부 도메인 검증 실패";
          ErrorCode mapped = res.getStatusCode().value() == 404
              ? ErrorCode.RESOURCE_NOT_FOUND
              : ErrorCode.INVALID_REQUEST;
          try {
            JsonNode errNode = objectMapper.readTree(res.getBody());
            if (errNode.hasNonNull("message")) {
              msg = errNode.get("message").asText();
            }
            String errCode = errNode.path("code").asText("");
            if ("NEXUS-403".equals(errCode)) {
              mapped = ErrorCode.OFFERING_NOT_APPLICABLE;
            } else if ("NEXUS-402".equals(errCode)) {
              mapped = ErrorCode.PRODUCT_NOT_AVAILABLE;
            }
          } catch (Exception ignored) {
            // Keep default sanitized error message if body cannot be parsed.
          }
          throw new BusinessException(mapped, msg);
        })
        .body(JsonNode.class);
  }
}
