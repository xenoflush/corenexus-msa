package io.corenexus.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.corenexus.catalog.repository.EpcBundleComponentRepository;
import io.corenexus.catalog.repository.EpcProductRepository;
import io.corenexus.catalog.repository.MarketingOfferingRepository;
import io.corenexus.catalog.repository.PartnerPolicyRepository;
import io.corenexus.catalog.service.CatalogDomainService;
import io.corenexus.catalog.service.CatalogDomainService.CreateProductCmd;
import io.corenexus.catalog.service.CatalogDomainService.ProductDto;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxEvent;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.core.security.NexusJwtTokenProvider;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:catalog_stage4;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "nexus.messaging.mode=local"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class CatalogPublishAndBundleTest {

  private final CatalogDomainService catalogService;
  private final EpcBundleComponentRepository bundleComponentRepository;
  private final EpcProductRepository productRepository;
  private final MarketingOfferingRepository offeringRepository;
  private final PartnerPolicyRepository partnerRepository;
  private final OutboxEventRepository outboxEventRepository;
  private final org.springframework.test.web.servlet.MockMvc mockMvc;
  private final NexusJwtTokenProvider tokenProvider;

  CatalogPublishAndBundleTest(
      CatalogDomainService catalogService,
      EpcBundleComponentRepository bundleComponentRepository,
      EpcProductRepository productRepository,
      MarketingOfferingRepository offeringRepository,
      PartnerPolicyRepository partnerRepository,
      OutboxEventRepository outboxEventRepository,
      org.springframework.test.web.servlet.MockMvc mockMvc,
      NexusJwtTokenProvider tokenProvider
  ) {
    this.catalogService = catalogService;
    this.bundleComponentRepository = bundleComponentRepository;
    this.productRepository = productRepository;
    this.offeringRepository = offeringRepository;
    this.partnerRepository = partnerRepository;
    this.outboxEventRepository = outboxEventRepository;
    this.mockMvc = mockMvc;
    this.tokenProvider = tokenProvider;
  }

  @BeforeEach
  void cleanTables() {
    bundleComponentRepository.deleteAll();
    offeringRepository.deleteAll();
    partnerRepository.deleteAll();
    productRepository.deleteAll();
    outboxEventRepository.deleteAll();
  }

  @Test
  void draftProductTransitionsToPublishedViaAdminRbacAndEmitsPublishedOutbox() throws Exception {
    ProductDto draft = catalogService.createProduct(new CreateProductCmd(
        "AI-NEW-01", "AI 프리미엄 4단계", "AI_SUBSCRIPTION", new BigDecimal("19900"),
        "CFS-AI-PRO", "RFS-AI-KEY", "MOBILE_BRAND", "SUBSCRIPTION", new BigDecimal("15"),
        "DRAFT", "{\"tokens\":10000}"));
    assertThat(draft.active()).isFalse();
    assertThat(draft.lifecycleStatus()).isEqualTo("DRAFT");
    assertThat(draft.productVersion()).isEqualTo(1);

    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));
    mockMvc.perform(post("/api/v1/epc/products/AI-NEW-01/publish")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
        .andExpect(status().isForbidden());

    String adminToken = tokenProvider.generateAccessToken("admin1", List.of("ROLE_ADMIN"));
    mockMvc.perform(post("/api/v1/epc/products/AI-NEW-01/publish")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.active").value(true))
        .andExpect(jsonPath("$.data.lifecycleStatus").value("PUBLISHED"))
        .andExpect(jsonPath("$.data.productVersion").value(2));

    List<OutboxEvent> publishedEvents = outboxEventRepository.findAll().stream()
        .filter(e -> "ProductPublishedPayload".equals(e.getEventType()) && "AI-NEW-01".equals(e.getAggregateId()))
        .toList();
    assertThat(publishedEvents).hasSize(2);
    assertThat(publishedEvents)
        .anySatisfy(ev -> assertThat(ev.getPayloadJson())
            .contains("\"lifecycleStatus\":\"PUBLISHED\"")
            .contains("\"productVersion\":2"));
  }

  @Test
  void bundleComponentMappingSupportsOneToManyAndRejectsSelfOrNestedBundle() {
    catalogService.createProduct(new CreateProductCmd(
        "GIGA-1G", "1G 인터넷", "WIRED", new BigDecimal("44000"),
        "CFS-FTTH", "RFS-PORT-OLT", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", null));
    catalogService.createProduct(new CreateProductCmd(
        "IPTV-ALL", "UHD IPTV", "MEDIA_IPTV", new BigDecimal("18000"),
        "CFS-IPTV", "RFS-MEDIA-STB", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", null));
    catalogService.createProduct(new CreateProductCmd(
        "BND-GIGA-TV", "유선+IPTV 결합", "BUNDLE", new BigDecimal("56000"),
        "CFS-BND", "RFS-BND", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", null));
    catalogService.createProduct(new CreateProductCmd(
        "BND-OTHER", "다른 결합상품", "BUNDLE", new BigDecimal("50000"),
        "CFS-BND2", "RFS-BND2", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", null));

    catalogService.addBundleComponent("BND-GIGA-TV", "GIGA-1G", 1, true);
    ProductDto fullBundle = catalogService.addBundleComponent("BND-GIGA-TV", "IPTV-ALL", 2, true);

    assertThat(fullBundle.components()).hasSize(2);
    assertThat(fullBundle.components())
        .extracting(c -> c.componentProductCode() + ":" + c.lineType())
        .containsExactly("GIGA-1G:WIRED", "IPTV-ALL:MEDIA_IPTV");

    assertThatThrownBy(() -> catalogService.addBundleComponent("BND-GIGA-TV", "BND-GIGA-TV", 3, false))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_REQUEST);

    assertThatThrownBy(() -> catalogService.addBundleComponent("BND-GIGA-TV", "BND-OTHER", 3, false))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_REQUEST);

    assertThatThrownBy(() -> catalogService.addBundleComponent("GIGA-1G", "IPTV-ALL", 1, true))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_REQUEST);
  }

  @Test
  void retireProductAndRemoveBundleComponentEnforceAdminRbacAndEmitOutbox() throws Exception {
    catalogService.createProduct(new CreateProductCmd(
        "RET-01", "종료 예정 상품", "WIRELESS", new BigDecimal("39000"),
        "CFS-5G", "RFS-MSISDN-5G", "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", null));
    catalogService.createProduct(new CreateProductCmd(
        "BND-RM", "해제 테스트 결합", "BUNDLE", new BigDecimal("49000"),
        "CFS-BND", "RFS-BND", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", null));
    catalogService.addBundleComponent("BND-RM", "RET-01", 1, true);

    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));
    String adminToken = tokenProvider.generateAccessToken("admin1", List.of("ROLE_ADMIN"));

    mockMvc.perform(post("/api/v1/epc/products/RET-01/retire")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
        .andExpect(status().isForbidden());

    mockMvc.perform(post("/api/v1/epc/products/RET-01/retire")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.active").value(false))
        .andExpect(jsonPath("$.data.lifecycleStatus").value("RETIRED"));

    assertThat(outboxEventRepository.findAll())
        .anyMatch(ev -> "ProductPublishedPayload".equals(ev.getEventType())
            && "RET-01".equals(ev.getAggregateId())
            && ev.getPayloadJson().contains("\"lifecycleStatus\":\"RETIRED\"")
            && ev.getPayloadJson().contains("\"active\":false"));

    mockMvc.perform(delete("/api/v1/epc/products/BND-RM/components/RET-01")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
        .andExpect(status().isForbidden());

    mockMvc.perform(delete("/api/v1/epc/products/BND-RM/components/RET-01")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.components").isEmpty());
  }
}
