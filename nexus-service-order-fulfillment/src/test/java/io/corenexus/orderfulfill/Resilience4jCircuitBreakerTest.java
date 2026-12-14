package io.corenexus.orderfulfill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.orderfulfill.client.RemoteLookupPort.RemoteProduct;
import io.corenexus.orderfulfill.client.Resilience4jRemoteLookupAdapter;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;

@SpringBootTest
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class Resilience4jCircuitBreakerTest {

  private static HttpServer mockCatalogServer;
  private static final AtomicInteger SERVER_STATUS = new AtomicInteger(200);

  private final Resilience4jRemoteLookupAdapter remoteAdapter;

  Resilience4jCircuitBreakerTest(Resilience4jRemoteLookupAdapter remoteAdapter) {
    this.remoteAdapter = remoteAdapter;
  }

  @BeforeAll
  static void startMockServer() throws IOException {
    mockCatalogServer = HttpServer.create(new InetSocketAddress(0), 0);
    mockCatalogServer.createContext("/api/v1/epc/products/", exchange -> {
      int status = SERVER_STATUS.get();
      String body = status == 200
          ? """
              {"success":true,"code":"OK","data":{"productCode":"CB-5G","productName":"서킷테스트","lineType":"WIRELESS","monthlyFee":50000,"cfsSpecCode":"C","rfsSpecCode":"R","active":true}}
              """
          : """
              {"success":false,"code":"ERR","message":"Downstream failure"}
              """;
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, bytes.length);
      try (OutputStream os = exchange.getResponseBody()) {
        os.write(bytes);
      }
    });
    mockCatalogServer.start();
  }

  @AfterAll
  static void stopMockServer() {
    if (mockCatalogServer != null) {
      mockCatalogServer.stop(0);
    }
  }

  @DynamicPropertySource
  static void registerProps(DynamicPropertyRegistry registry) {
    String baseUrl = "http://localhost:" + mockCatalogServer.getAddress().getPort();
    registry.add("nexus.services.catalog-uri", () -> baseUrl);
    registry.add("nexus.services.party-crm-uri", () -> "http://localhost:19999");
    registry.add("spring.datasource.url", () -> "jdbc:h2:mem:cb_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
    registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
    registry.add("spring.datasource.username", () -> "sa");
    registry.add("spring.datasource.password", () -> "");
  }

  @Test
  @DisplayName("Catalog 503 장애 시 단기 캐시된 상품은 폴백으로 서빙하고 미캐시 또는 Party 장애 시 NEXUS-503을 반환한다")
  void circuitBreaker_servesCachedCatalogFallbackAndSanitizesUncachedFailures() {
    SERVER_STATUS.set(200);
    RemoteProduct warm = remoteAdapter.fetchProduct("CB-5G");
    assertThat(warm.productName()).isEqualTo("서킷테스트");

    SERVER_STATUS.set(503);
    RemoteProduct fallback = remoteAdapter.fetchProduct("CB-5G");
    assertThat(fallback.productCode()).isEqualTo("CB-5G");

    assertThatThrownBy(() -> remoteAdapter.fetchProduct("UNCACHED-PROD"))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);

    assertThatThrownBy(() -> remoteAdapter.fetchParty(1L))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
  }
}
