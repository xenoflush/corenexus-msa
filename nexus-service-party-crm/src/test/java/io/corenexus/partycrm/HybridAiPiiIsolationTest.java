package io.corenexus.partycrm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxEventRepository;
import io.corenexus.core.security.NexusJwtTokenProvider;
import io.corenexus.partycrm.ai.AiAdvisorPort.AnonymizedCustomerContext;
import io.corenexus.partycrm.ai.PiiScrubbingSanitizer;
import io.corenexus.partycrm.ai.PublicCloudAiAdvisorAdapter;
import io.corenexus.partycrm.repository.AiRecommendationAuditRepository;
import io.corenexus.partycrm.repository.BillingAccountRepository;
import io.corenexus.partycrm.repository.CrmOrderRefRepository;
import io.corenexus.partycrm.repository.CrmTicketRepository;
import io.corenexus.partycrm.repository.PartyRepository;
import io.corenexus.partycrm.service.PartyCrmDomainService;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreatePartyCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreateTicketCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.PartyDto;
import io.corenexus.partycrm.service.PartyCrmDomainService.TicketDto;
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
    "spring.datasource.url=jdbc:h2:mem:partycrm_stage4;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "nexus.messaging.mode=local"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class HybridAiPiiIsolationTest {

  private final PartyCrmDomainService crmService;
  private final PiiScrubbingSanitizer piiSanitizer;
  private final PartyRepository partyRepository;
  private final BillingAccountRepository billingAccountRepository;
  private final CrmTicketRepository ticketRepository;
  private final CrmOrderRefRepository orderRefRepository;
  private final AiRecommendationAuditRepository aiAuditRepository;
  private final OutboxEventRepository outboxEventRepository;
  private final MockMvc mockMvc;
  private final NexusJwtTokenProvider tokenProvider;

  HybridAiPiiIsolationTest(
      PartyCrmDomainService crmService,
      PiiScrubbingSanitizer piiSanitizer,
      PartyRepository partyRepository,
      BillingAccountRepository billingAccountRepository,
      CrmTicketRepository ticketRepository,
      CrmOrderRefRepository orderRefRepository,
      AiRecommendationAuditRepository aiAuditRepository,
      OutboxEventRepository outboxEventRepository,
      MockMvc mockMvc,
      NexusJwtTokenProvider tokenProvider
  ) {
    this.crmService = crmService;
    this.piiSanitizer = piiSanitizer;
    this.partyRepository = partyRepository;
    this.billingAccountRepository = billingAccountRepository;
    this.ticketRepository = ticketRepository;
    this.orderRefRepository = orderRefRepository;
    this.aiAuditRepository = aiAuditRepository;
    this.outboxEventRepository = outboxEventRepository;
    this.mockMvc = mockMvc;
    this.tokenProvider = tokenProvider;
  }

  @BeforeEach
  void cleanup() {
    aiAuditRepository.deleteAll();
    ticketRepository.deleteAll();
    orderRefRepository.deleteAll();
    billingAccountRepository.deleteAll();
    partyRepository.deleteAll();
    outboxEventRepository.deleteAll();
  }

  @Test
  void piiSanitizerScrubsSensitivePatternsAndBlocksDirectLeak() {
    var scrubbed = piiSanitizer.sanitizeTicketContext(
        "ANON-1234ABCD", "RETENTION",
        "김넥서스 고객 010-9876-5432 주민 900101-1234567 타사이동 검토", "COMPLETED", "김넥서스");

    assertThat(scrubbed.scrubbedSummary())
        .doesNotContain("김넥서스")
        .doesNotContain("010-9876-5432")
        .doesNotContain("900101-1234567")
        .contains("[REDACTED_NAME]")
        .contains("[REDACTED_PHONE]")
        .contains("[REDACTED_ID]");

    assertThatThrownBy(() -> piiSanitizer.sanitizeCustomerContext(
        "ANON-1234ABCD", "010-1111-2222", 50, List.of(), List.of(), "김넥서스"))
        .isInstanceOf(BusinessException.class)
        .extracting(ex -> ((BusinessException) ex).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_REQUEST);

    assertThatThrownBy(() -> piiSanitizer.sanitizeCustomerContext(
        "RAW-KEY", "VIP_FAMILY", 50, List.of(), List.of(), "김넥서스"))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  void cloudAiRecommendAndTicketAssistUsePseudonymAndWriteNonPiiAudit() throws Exception {
    PartyDto party = crmService.createParty(new CreatePartyCmd(
        "INDIVIDUAL", "홍길동", "920505-1234567", "010-8765-4321", "VIP_FAMILY", 120));
    assertThat(party.pseudonymKey()).startsWith("ANON-");

    TicketDto ticket = crmService.createTicket(new CreateTicketCmd(
        party.partyId(), null, "RETENTION", "홍길동 고객 010-8765-4321 타사 이동 문의"));

    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));

    mockMvc.perform(get("/api/v1/crm/parties/{partyId}/ai-recommendations", party.partyId())
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.pseudonymKey").value(party.pseudonymKey()))
        .andExpect(jsonPath("$.data.modelProvider").value("LOCAL_HYBRID_SIMULATOR"))
        .andExpect(jsonPath("$.data.recommendations[0].productCode").isNotEmpty());

    mockMvc.perform(post("/api/v1/crm/tickets/{ticketId}/ai-assist", ticket.ticketId())
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.pseudonymKey").value(party.pseudonymKey()))
        .andExpect(jsonPath("$.data.scrubbedSummary").value("[REDACTED_NAME] 고객 [REDACTED_PHONE] 타사 이동 문의"))
        .andExpect(jsonPath("$.data.assistResult.suggestedOfferingCode").value("OFF-ALL-10"));

    var audits = aiAuditRepository.findAll();
    assertThat(audits).hasSize(2);
    assertThat(audits).allSatisfy(audit -> assertThat(audit.getSanitizedContext())
        .doesNotContain("홍길동")
        .doesNotContain("010-8765-4321")
        .doesNotContain("920505"));
  }

  @Test
  void createBillingAccountPersistsAndEmitsPartyAccountUpsertedOutbox() throws Exception {
    PartyDto party = crmService.createParty(new CreatePartyCmd(
        "ORGANIZATION", "코어넥서스법인", "110111-0001234", "02-6100-1234", "B2B_ENTERPRISE", 500));

    String agentToken = tokenProvider.generateAccessToken("agent1", List.of("ROLE_AGENT"));
    String body = """
        {"accountName":"B2B 6G 통합법인계정","accountType":"B2B_CORP","billingCycleDay":20,"consolidated":true}
        """;

    mockMvc.perform(post("/api/v1/parties/{partyId}/accounts", party.partyId())
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + agentToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.accountType").value("B2B_CORP"))
        .andExpect(jsonPath("$.data.consolidated").value(true));

    assertThat(billingAccountRepository.findByPartyIdOrderByAccountIdAsc(party.partyId())).hasSize(2);
    assertThat(outboxEventRepository.findAll())
        .filteredOn(ev -> "PartyAccountUpsertedPayload".equals(ev.getEventType()))
        .hasSize(2);
  }

  @Test
  void engineerBlockedFromAiAuditsAndCloudAiAdapterBlocksSsrfWithLocalFallback() throws Exception {
    String engineerToken = tokenProvider.generateAccessToken("engineer1", List.of("ROLE_ENGINEER"));
    mockMvc.perform(get("/api/v1/crm/ai-audits")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + engineerToken))
        .andExpect(status().isForbidden());

    assertThatThrownBy(() -> new PublicCloudAiAdvisorAdapter("http://169.254.169.254/latest/meta-data", ""))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("SSRF");
    assertThatThrownBy(() -> new PublicCloudAiAdvisorAdapter("http://evil.example/v1", ""))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("HTTPS");
    assertThatThrownBy(() -> new PublicCloudAiAdvisorAdapter("https://user:pass@api.example/v1", ""))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("userinfo");

    PublicCloudAiAdvisorAdapter adapter = new PublicCloudAiAdvisorAdapter("http://127.0.0.1:1", "dummy-key");
    var fallbackRecs = adapter.recommendPlans(new AnonymizedCustomerContext(
        "ANON-TEST1234", "VIP_FAMILY", 60, List.of("WIRELESS"), List.of("5GX-PRIM-01")));
    assertThat(fallbackRecs).isNotEmpty();
  }
}
