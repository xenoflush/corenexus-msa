package io.corenexus.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.corenexus.billing.domain.BillingCharge;
import io.corenexus.billing.domain.BillingUsageLedger;
import io.corenexus.billing.repository.BillingAccountRefRepository;
import io.corenexus.billing.repository.BillingChargeRepository;
import io.corenexus.billing.repository.BillingOfferingRefRepository;
import io.corenexus.billing.repository.BillingOrderRefRepository;
import io.corenexus.billing.repository.BillingPartnerRefRepository;
import io.corenexus.billing.repository.BillingPartyRefRepository;
import io.corenexus.billing.repository.BillingProductRefRepository;
import io.corenexus.billing.repository.BillingUsageLedgerRepository;
import io.corenexus.billing.service.BillingDomainService;
import io.corenexus.core.event.NexusEvents.OrderCancelledPayload;
import io.corenexus.core.event.NexusEvents.OrderConvertedPayload;
import io.corenexus.core.event.NexusEvents.OrderSnapshotPayload;
import io.corenexus.core.event.NexusEvents.PartyAccountUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartyUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ProductPublishedPayload;
import io.corenexus.core.event.NexusEvents.ServiceActivatedPayload;
import io.corenexus.core.event.NexusEvents.UsageMeteredPayload;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.security.NexusJwtTokenProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:billing_stage4;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "nexus.messaging.mode=local"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class ConsolidatedBillingAndUsageTest {

  private final BillingDomainService billingService;
  private final BillingChargeRepository chargeRepository;
  private final BillingUsageLedgerRepository usageLedgerRepository;
  private final BillingOrderRefRepository orderRefRepository;
  private final BillingAccountRefRepository accountRefRepository;
  private final BillingProductRefRepository productRefRepository;
  private final BillingOfferingRefRepository offeringRefRepository;
  private final BillingPartnerRefRepository partnerRefRepository;
  private final BillingPartyRefRepository partyRefRepository;
  private final MockMvc mockMvc;
  private final NexusJwtTokenProvider tokenProvider;

  ConsolidatedBillingAndUsageTest(
      BillingDomainService billingService,
      BillingChargeRepository chargeRepository,
      BillingUsageLedgerRepository usageLedgerRepository,
      BillingOrderRefRepository orderRefRepository,
      BillingAccountRefRepository accountRefRepository,
      BillingProductRefRepository productRefRepository,
      BillingOfferingRefRepository offeringRefRepository,
      BillingPartnerRefRepository partnerRefRepository,
      BillingPartyRefRepository partyRefRepository,
      MockMvc mockMvc,
      NexusJwtTokenProvider tokenProvider
  ) {
    this.billingService = billingService;
    this.chargeRepository = chargeRepository;
    this.usageLedgerRepository = usageLedgerRepository;
    this.orderRefRepository = orderRefRepository;
    this.accountRefRepository = accountRefRepository;
    this.productRefRepository = productRefRepository;
    this.offeringRefRepository = offeringRefRepository;
    this.partnerRefRepository = partnerRefRepository;
    this.partyRefRepository = partyRefRepository;
    this.mockMvc = mockMvc;
    this.tokenProvider = tokenProvider;
  }

  @BeforeEach
  void reset() {
    usageLedgerRepository.deleteAll();
    chargeRepository.deleteAll();
    orderRefRepository.deleteAll();
    accountRefRepository.deleteAll();
    offeringRefRepository.deleteAll();
    partnerRefRepository.deleteAll();
    productRefRepository.deleteAll();
    partyRefRepository.deleteAll();
  }

  @Test
  void consolidatedStatementAggregatesMultipleBrandsAndUsageWithoutCartesianFanOut() throws Exception {
    LocalDate firstDay = LocalDate.now().withDayOfMonth(1);
    String billingYm = firstDay.format(DateTimeFormatter.ofPattern("yyyyMM"));

    billingService.upsertPartyRef(new PartyUpsertedPayload(501L, "통합고객", "010-****-1111", "ACTIVE"));
    billingService.upsertBillingAccountRef(
        new PartyAccountUpsertedPayload(9001L, 501L, "무선+유선+B2B 통합청구", "FAMILY_BUNDLE", "Y"));

    billingService.upsertPublishedProductRef(new ProductPublishedPayload(
        "P-5G-50K", "5G 무선", "WIRELESS", "MOBILE_BRAND", "FLAT",
        new BigDecimal("50000"), BigDecimal.ZERO, 1, "PUBLISHED", true));
    billingService.upsertPublishedProductRef(new ProductPublishedPayload(
        "P-6G-B2B", "6G B2B 슬라이스", "SLICE_6G", "B2B_LINK_BRAND", "USAGE_TIER",
        new BigDecimal("30000"), new BigDecimal("500"), 1, "PUBLISHED", true));

    billingService.upsertOrderRef(new OrderSnapshotPayload("ORD-501-A", 501L, "P-5G-50K", null, null, "WIRELESS", "COMPLETED"));
    billingService.upsertOrderRef(new OrderSnapshotPayload("ORD-501-B", 501L, "P-6G-B2B", null, null, "SLICE_6G", "COMPLETED"));

    BillingCharge first = billingService.recordInitialCharge(
        new ServiceActivatedPayload("ORD-501-A", "SO-1", 501L, "P-5G-50K", null, null, firstDay));
    BillingCharge second = billingService.recordInitialCharge(
        new ServiceActivatedPayload("ORD-501-B", "SO-2", 501L, "P-6G-B2B", null, null, firstDay));
    assertThat(first.getProratedAmount()).isEqualByComparingTo("50000");
    assertThat(second.getProratedAmount()).isEqualByComparingTo("30000");

    // Record two metered usage rows totaling 15,000 and verify duplicate usageId idempotency.
    BillingUsageLedger u1 = billingService.recordUsageCharge(
        new UsageMeteredPayload("USG-1", "ORD-501-B", 501L, 9001L, "SLICE_6G_GB", new BigDecimal("10"), billingYm));
    BillingUsageLedger u1Dup = billingService.recordUsageCharge(
        new UsageMeteredPayload("USG-1", "ORD-501-B", 501L, 9001L, "SLICE_6G_GB", new BigDecimal("10"), billingYm));
    BillingUsageLedger u2 = billingService.recordUsageCharge(
        new UsageMeteredPayload("USG-2", "ORD-501-B", 501L, 9001L, "SLICE_6G_GB", new BigDecimal("20"), billingYm));

    assertThat(u1.getChargeAmount()).isEqualByComparingTo("5000");
    assertThat(u1Dup.getUsageId()).isEqualTo("USG-1");
    assertThat(u2.getChargeAmount()).isEqualByComparingTo("10000");

    String billingToken = tokenProvider.generateAccessToken("billing1", List.of("ROLE_BILLING_ADMIN"));
    mockMvc.perform(get("/api/v1/billing/account-statements")
            .param("billingYm", billingYm)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + billingToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].accountId").value(9001))
        .andExpect(jsonPath("$.data.items[0].subscriptionTotal").value(80000))
        .andExpect(jsonPath("$.data.items[0].usageTotal").value(15000))
        .andExpect(jsonPath("$.data.items[0].grandTotal").value(95000))
        .andExpect(jsonPath("$.data.items[0].itemCount").value(4));
  }

  @Test
  void bundleDiscountRequiresTwoLinesAndUsageEndpointEnforcesRbac() throws Exception {
    LocalDate firstDay = LocalDate.now().withDayOfMonth(1);
    String billingYm = firstDay.format(DateTimeFormatter.ofPattern("yyyyMM"));

    billingService.upsertPartyRef(new PartyUpsertedPayload(601L, "단회선", "010-****-2222", "ACTIVE"));
    billingService.upsertPublishedProductRef(new ProductPublishedPayload(
        "P-ONE", "단독", "WIRELESS", "MOBILE_BRAND", "FLAT",
        new BigDecimal("40000"), BigDecimal.ZERO, 1, "PUBLISHED", true));
    billingService.upsertOrderRef(new OrderSnapshotPayload("ORD-601-1", 601L, "P-ONE", null, null, "WIRELESS", "COMPLETED"));
    billingService.recordInitialCharge(
        new ServiceActivatedPayload("ORD-601-1", "SO-601", 601L, "P-ONE", null, null, firstDay));

    assertThatThrownBy(() -> billingService.applyBundleCrossDiscount(601L, "ORD-601-1", billingYm))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_REQUEST);

    // Add second line for party 601 and test cross discount + conversion settlement + RBAC.
    billingService.upsertOrderRef(new OrderSnapshotPayload("ORD-601-2", 601L, "P-ONE", null, null, "WIRED", "COMPLETED"));
    billingService.recordInitialCharge(
        new ServiceActivatedPayload("ORD-601-2", "SO-602", 601L, "P-ONE", null, null, firstDay));

    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));
    String billingToken = tokenProvider.generateAccessToken("billing1", List.of("ROLE_BILLING_ADMIN"));

    mockMvc.perform(post("/api/v1/billing/bundle-discount")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"partyId\":601,\"orderNo\":\"ORD-601-1\",\"billingYm\":\"" + billingYm + "\"}"))
        .andExpect(status().isForbidden());

    mockMvc.perform(post("/api/v1/billing/bundle-discount")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + billingToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"partyId\":601,\"orderNo\":\"ORD-601-1\",\"billingYm\":\"" + billingYm + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.proratedAmount").value(-6000));

    BillingCharge convCredit = billingService.recordConversionSettlement(new OrderConvertedPayload(
        "ORD-601-NEW", "ORD-601-1", 601L, null, "ONE_STOP_CONVERSION", "P-ONE", firstDay));
    assertThat(convCredit.getChargeType()).isEqualTo("CONVERSION_SETTLEMENT");
    assertThat(convCredit.getProratedAmount()).isEqualByComparingTo("-20000");
  }

  @Test
  void propagatesSecondBillingAccountBlocksBolaAndExcludesCancelledLinesFromBundleDiscount() throws Exception {
    LocalDate firstDay = LocalDate.now().withDayOfMonth(1);
    String billingYm = firstDay.format(DateTimeFormatter.ofPattern("yyyyMM"));

    billingService.upsertPartyRef(new PartyUpsertedPayload(701L, "다계정고객", "010-****-3333", "ACTIVE"));
    billingService.upsertBillingAccountRef(
        new PartyAccountUpsertedPayload(9101L, 701L, "기본 개인계정", "PERSONAL", "N"));
    billingService.upsertBillingAccountRef(
        new PartyAccountUpsertedPayload(9102L, 701L, "가족 결합계정", "FAMILY_BUNDLE", "Y"));
    billingService.upsertPublishedProductRef(new ProductPublishedPayload(
        "P-ACC", "계정분리상품", "WIRELESS", "MOBILE_BRAND", "FLAT",
        new BigDecimal("30000"), BigDecimal.ZERO, 1, "PUBLISHED", true));

    billingService.upsertOrderRef(new OrderSnapshotPayload(
        "ORD-701-A", 701L, "P-ACC", null, null, "WIRELESS", "COMPLETED", 9102L));
    billingService.recordInitialCharge(new ServiceActivatedPayload(
        "ORD-701-A", "SO-701-A", 701L, "P-ACC", null, null, firstDay, 9102L));

    String billingToken = tokenProvider.generateAccessToken("billing1", List.of("ROLE_BILLING_ADMIN"));
    String engineerToken = tokenProvider.generateAccessToken("engineer1", List.of("ROLE_ENGINEER"));

    mockMvc.perform(get("/api/v1/billing/account-statements")
            .param("billingYm", billingYm)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + billingToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[?(@.accountId==9102)].grandTotal").value(30000));

    // Engineer must be blocked from billing GET endpoints (domain-scoped RBAC).
    mockMvc.perform(get("/api/v1/billing/charges")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + engineerToken))
        .andExpect(status().isForbidden());

    // Cross-party BOLA attempt must fail with FORBIDDEN.
    assertThatThrownBy(() -> billingService.recordUsageCharge(new UsageMeteredPayload(
        "USG-BOLA", "ORD-701-A", 999L, 9102L, "AI_TOKEN", BigDecimal.TEN, billingYm)))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.FORBIDDEN);

    assertThatThrownBy(() -> billingService.applyBundleCrossDiscount(999L, "ORD-701-A", billingYm))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.FORBIDDEN);

    // Cancel one of two lines and verify cross-discount rejects the remaining single active line.
    billingService.upsertOrderRef(new OrderSnapshotPayload(
        "ORD-701-B", 701L, "P-ACC", null, null, "WIRED", "COMPLETED", 9102L));
    billingService.recordInitialCharge(new ServiceActivatedPayload(
        "ORD-701-B", "SO-701-B", 701L, "P-ACC", null, null, firstDay, 9102L));
    billingService.recordCancelAdjustment(new OrderCancelledPayload(
        "ORD-701-B", "SO-701-B", 701L, "당일 취소", firstDay));

    assertThatThrownBy(() -> billingService.applyBundleCrossDiscount(701L, "ORD-701-A", billingYm))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_REQUEST);
  }
}
