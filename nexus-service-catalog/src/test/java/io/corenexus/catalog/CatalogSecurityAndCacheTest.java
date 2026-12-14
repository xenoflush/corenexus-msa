package io.corenexus.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.corenexus.core.security.NexusJwtTokenProvider;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:catalog_sec_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password="
})
class CatalogSecurityAndCacheTest {

  private final MockMvc mockMvc;
  private final NexusJwtTokenProvider tokenProvider;
  private final CacheManager cacheManager;

  CatalogSecurityAndCacheTest(
      MockMvc mockMvc,
      NexusJwtTokenProvider tokenProvider,
      CacheManager cacheManager
  ) {
    this.mockMvc = mockMvc;
    this.tokenProvider = tokenProvider;
    this.cacheManager = cacheManager;
  }

  @Test
  @DisplayName("Catalog 상품 등록은 ADMIN 전용이며 Caffeine 단기 캐시가 정상 동작한다")
  void catalog_enforcesAdminRbacAndCachesLookups() throws Exception {
    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));
    String adminToken = tokenProvider.generateAccessToken("admin1", List.of("ROLE_ADMIN"));

    String payload = """
        {"productCode":"CACHE-5G","productName":"캐시상품","lineType":"WIRELESS","monthlyFee":55000,"cfsSpecCode":"CFS-1","rfsSpecCode":"RFS-1"}
        """;

    mockMvc.perform(post("/api/v1/epc/products")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content(payload))
        .andExpect(status().isForbidden());

    mockMvc.perform(post("/api/v1/epc/products")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content(payload))
        .andExpect(status().isOk());

    mockMvc.perform(get("/api/v1/epc/products/CACHE-5G")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.productCode").value("CACHE-5G"));

    assertThat(cacheManager.getCache("catalogProducts").get("CACHE-5G")).isNotNull();
  }
}
