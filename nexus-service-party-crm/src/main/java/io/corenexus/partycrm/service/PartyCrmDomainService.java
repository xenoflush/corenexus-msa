package io.corenexus.partycrm.service;

import io.corenexus.core.api.PageResult;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.PartyAccountUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartyUpsertedPayload;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxPublisher;
import io.corenexus.core.security.PiiMaskingUtils;
import io.corenexus.partycrm.ai.AiAdvisorPort;
import io.corenexus.partycrm.ai.AiAdvisorPort.AnonymizedCustomerContext;
import io.corenexus.partycrm.ai.AiAdvisorPort.AnonymizedTicketContext;
import io.corenexus.partycrm.ai.AiAdvisorPort.PlanRecommendation;
import io.corenexus.partycrm.ai.AiAdvisorPort.TicketAssistResult;
import io.corenexus.partycrm.ai.PiiScrubbingSanitizer;
import io.corenexus.partycrm.domain.AiRecommendationAudit;
import io.corenexus.partycrm.domain.BillingAccount;
import io.corenexus.partycrm.domain.CrmOrderRef;
import io.corenexus.partycrm.domain.CrmTicket;
import io.corenexus.partycrm.domain.Party;
import io.corenexus.partycrm.domain.SharedCommonCode;
import io.corenexus.partycrm.repository.AiRecommendationAuditRepository;
import io.corenexus.partycrm.repository.BillingAccountRepository;
import io.corenexus.partycrm.repository.CrmOrderRefRepository;
import io.corenexus.partycrm.repository.CrmTicketRepository;
import io.corenexus.partycrm.repository.PartyRepository;
import io.corenexus.partycrm.repository.SharedCommonCodeRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service handling Party master, Consolidated Billing Accounts, CRM tickets, and Zero-PII Cloud AI advice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PartyCrmDomainService {

  private static final Set<String> ALLOWED_PARTY_TYPES = Set.of("INDIVIDUAL", "ORGANIZATION");
  private static final Set<String> ALLOWED_PARTY_STATUS = Set.of("ACTIVE", "SUSPENDED", "TERMINATED");
  private static final Set<String> ALLOWED_ACCOUNT_TYPES = Set.of("PERSONAL", "FAMILY_BUNDLE", "B2B_CORP");
  private static final Set<String> ALLOWED_CATEGORIES = Set.of("INQUIRY", "COMPLAINT", "RETENTION");
  private static final Map<String, Set<String>> TICKET_TRANSITIONS = Map.of(
      "OPEN", Set.of("IN_PROGRESS", "RESOLVED", "CLOSED"),
      "IN_PROGRESS", Set.of("RESOLVED", "CLOSED"),
      "RESOLVED", Set.of("CLOSED", "IN_PROGRESS"),
      "CLOSED", Set.of()
  );

  private final PartyRepository partyRepository;
  private final BillingAccountRepository billingAccountRepository;
  private final SharedCommonCodeRepository commonCodeRepository;
  private final CrmTicketRepository ticketRepository;
  private final CrmOrderRefRepository orderRefRepository;
  private final AiRecommendationAuditRepository aiAuditRepository;
  private final PiiScrubbingSanitizer piiSanitizer;
  private final AiAdvisorPort aiAdvisorPort;
  private final OutboxPublisher outboxPublisher;

  @Transactional(readOnly = true)
  public PageResult<PartyDto> listParties(int page, int size) {
    Page<Party> partyPage = partyRepository.findAllByOrderByCreatedAtDesc(
        PageResult.pageRequest(page, size));
    return PageResult.map(partyPage, this::toPartyDto);
  }

  @Transactional(readOnly = true)
  public PartyDto getParty(Long partyId) {
    return partyRepository.findById(partyId)
        .map(this::toPartyDto)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "고객을 찾을 수 없습니다: " + partyId));
  }

  @Transactional
  public PartyDto createParty(CreatePartyCmd cmd) {
    if (!ALLOWED_PARTY_TYPES.contains(cmd.partyType())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 고객 유형입니다.");
    }
    Party saved = partyRepository.save(new Party(
        cmd.partyType(),
        cmd.partyName().trim(),
        PiiMaskingUtils.maskIdentifier(cmd.identifierNo()),
        PiiMaskingUtils.maskPhone(cmd.phoneNumber()),
        "ACTIVE",
        cmd.customerSegment(),
        cmd.monthlyDataGb()
    ));
    String defaultAcctType = "ORGANIZATION".equalsIgnoreCase(cmd.partyType()) ? "B2B_CORP" : "PERSONAL";
    String defaultAcctName = "ORGANIZATION".equalsIgnoreCase(cmd.partyType())
        ? "법인 통합 청구계정" : "기본 통합 청구계정";
    BillingAccount account = billingAccountRepository.save(
        new BillingAccount(saved.getPartyId(), defaultAcctName, defaultAcctType, 1, true));
    publishPartyOutbox(saved);
    publishAccountOutbox(account);
    log.info("고객 및 기본 청구계정 등록 - partyId: {}, pseudonym: {}, accountId: {}",
        saved.getPartyId(), saved.getPseudonymKey(), account.getAccountId());
    return toPartyDto(saved);
  }

  @Transactional
  public PartyDto updatePartyStatus(Long partyId, String newStatus) {
    if (!ALLOWED_PARTY_STATUS.contains(newStatus)) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 고객 상태입니다.");
    }
    Party party = partyRepository.findById(partyId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "고객을 찾을 수 없습니다."));
    party.changeStatus(newStatus);
    publishPartyOutbox(party);
    return toPartyDto(party);
  }

  @Transactional(readOnly = true)
  public List<BillingAccountDto> listBillingAccounts(Long partyId) {
    if (!partyRepository.existsById(partyId)) {
      throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "고객을 찾을 수 없습니다.");
    }
    return billingAccountRepository.findByPartyIdOrderByAccountIdAsc(partyId).stream()
        .map(this::toAccountDto)
        .toList();
  }

  @Transactional
  public BillingAccountDto createBillingAccount(Long partyId, CreateBillingAccountCmd cmd) {
    if (!partyRepository.existsById(partyId)) {
      throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "고객을 찾을 수 없습니다.");
    }
    if (!ALLOWED_ACCOUNT_TYPES.contains(cmd.accountType())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 청구계정 유형입니다.");
    }
    BillingAccount saved = billingAccountRepository.save(new BillingAccount(
        partyId, cmd.accountName().trim(), cmd.accountType(), cmd.billingCycleDay(), cmd.consolidated()));
    publishAccountOutbox(saved);
    return toAccountDto(saved);
  }

  @Transactional
  public AiPlanRecommendationView recommendPlansWithCloudAi(Long partyId) {
    Party party = partyRepository.findById(partyId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "고객을 찾을 수 없습니다."));
    party.ensurePseudonymKey();
    List<CrmOrderRef> activeRefs = orderRefRepository.findByPartyIdOrderByUpdatedAtDesc(partyId);
    List<String> productCodes = activeRefs.stream().map(CrmOrderRef::getProductCode).distinct().toList();
    List<String> channels = activeRefs.stream().map(CrmOrderRef::getOrderChannel).distinct().toList();

    AnonymizedCustomerContext anonymized = piiSanitizer.sanitizeCustomerContext(
        party.getPseudonymKey(),
        party.getCustomerSegment(),
        party.getMonthlyDataGb(),
        productCodes,
        channels,
        party.getPartyName()
    );

    List<PlanRecommendation> recommendations = aiAdvisorPort.recommendPlans(anonymized);
    String codesSummary = recommendations.stream().map(PlanRecommendation::productCode).collect(Collectors.joining(","));
    String sanitizedSummary = "segment=" + anonymized.customerSegment()
        + ",usageGb=" + anonymized.monthlyDataGb()
        + ",channels=" + String.join("|", anonymized.activeChannels());
    aiAuditRepository.save(new AiRecommendationAudit(
        anonymized.pseudonymKey(),
        "PLAN_RECOMMEND",
        sanitizedSummary,
        codesSummary,
        aiAdvisorPort.providerName()
    ));

    log.info("하이브리드 AI 비식별 요금추천 완료 - pseudonym: {}, provider: {}",
        anonymized.pseudonymKey(), aiAdvisorPort.providerName());
    return new AiPlanRecommendationView(
        partyId, anonymized.pseudonymKey(), aiAdvisorPort.providerName(), sanitizedSummary, recommendations);
  }

  @Transactional
  public AiTicketAssistView assistTicketWithCloudAi(Long ticketId) {
    CrmTicket ticket = ticketRepository.findById(ticketId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "상담 티켓을 찾을 수 없습니다."));
    Party party = partyRepository.findById(ticket.getPartyId())
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "고객을 찾을 수 없습니다."));
    party.ensurePseudonymKey();
    CrmOrderRef orderRef = ticket.getRelatedOrderNo() == null
        ? null
        : orderRefRepository.findById(ticket.getRelatedOrderNo()).orElse(null);

    AnonymizedTicketContext anonymized = piiSanitizer.sanitizeTicketContext(
        party.getPseudonymKey(),
        ticket.getCategory(),
        ticket.getSummary(),
        orderRef != null ? orderRef.getOrderStatus() : "NONE",
        party.getPartyName()
    );

    TicketAssistResult result = aiAdvisorPort.assistTicket(anonymized);
    aiAuditRepository.save(new AiRecommendationAudit(
        anonymized.pseudonymKey(),
        "TICKET_ASSIST",
        anonymized.scrubbedSummary(),
        result.suggestedOfferingCode(),
        aiAdvisorPort.providerName()
    ));
    return new AiTicketAssistView(
        ticketId, anonymized.pseudonymKey(), aiAdvisorPort.providerName(), anonymized.scrubbedSummary(), result);
  }

  @Transactional(readOnly = true)
  public PageResult<AiRecommendationAudit> listAiAudits(int page, int size) {
    return PageResult.from(aiAuditRepository.findAllByOrderByCreatedAtDesc(PageResult.pageRequest(page, size)));
  }

  @Transactional(readOnly = true)
  public List<CommonCodeDto> listCommonCodes(String codeGroup) {
    List<SharedCommonCode> codes = (codeGroup == null || codeGroup.isBlank())
        ? commonCodeRepository.findAllByUseYnOrderByIdCodeGroupAscSortOrderAsc("Y")
        : commonCodeRepository.findByIdCodeGroupAndUseYnOrderBySortOrderAsc(codeGroup, "Y");
    return codes.stream()
        .map(c -> new CommonCodeDto(c.getId().getCodeGroup(), c.getId().getCodeValue(), c.getCodeName(), c.getSortOrder()))
        .toList();
  }

  @Transactional
  public TicketDto createTicket(CreateTicketCmd cmd) {
    if (!ALLOWED_CATEGORIES.contains(cmd.category())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 상담 유형입니다.");
    }
    Party party = partyRepository.findById(cmd.partyId())
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "고객을 찾을 수 없습니다."));

    String orderNo = (cmd.relatedOrderNo() == null || cmd.relatedOrderNo().isBlank())
        ? null
        : cmd.relatedOrderNo().trim();
    CrmOrderRef orderRef = orderNo == null ? null : orderRefRepository.findById(orderNo).orElse(null);

    CrmTicket saved = ticketRepository.save(new CrmTicket(
        party.getPartyId(), orderNo, cmd.category(), "OPEN", cmd.summary().trim()));
    return toTicketDto(saved, party, orderRef);
  }

  @Transactional
  public TicketDto updateTicketStatus(Long ticketId, String nextStatus) {
    CrmTicket ticket = ticketRepository.findById(ticketId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "상담 티켓을 찾을 수 없습니다."));
    if (!TICKET_TRANSITIONS.getOrDefault(ticket.getStatus(), Set.of()).contains(nextStatus)) {
      throw new BusinessException(ErrorCode.INVALID_STATE_TRANSITION,
          "티켓 상태 전이가 불가합니다: " + ticket.getStatus() + " -> " + nextStatus);
    }
    ticket.transitionStatus(nextStatus);
    Party party = partyRepository.findById(ticket.getPartyId()).orElse(null);
    CrmOrderRef orderRef = ticket.getRelatedOrderNo() == null
        ? null
        : orderRefRepository.findById(ticket.getRelatedOrderNo()).orElse(null);
    return toTicketDto(ticket, party, orderRef);
  }

  @Transactional(readOnly = true)
  public PageResult<TicketDto> listTickets(Long partyId, int page, int size) {
    Pageable pageable = PageResult.pageRequest(page, size);
    Page<CrmTicket> ticketPage = (partyId == null)
        ? ticketRepository.findAllByOrderByCreatedAtDesc(pageable)
        : ticketRepository.findByPartyIdOrderByCreatedAtDesc(partyId, pageable);
    List<CrmTicket> tickets = ticketPage.getContent();
    if (tickets.isEmpty()) {
      return new PageResult<>(List.of(), ticketPage.getNumber(), ticketPage.getSize(),
          ticketPage.getTotalElements(), ticketPage.getTotalPages());
    }
    Set<Long> partyIds = tickets.stream().map(CrmTicket::getPartyId).collect(Collectors.toSet());
    Set<String> orderNos = tickets.stream()
        .map(CrmTicket::getRelatedOrderNo)
        .filter(no -> no != null && !no.isBlank())
        .collect(Collectors.toSet());

    Map<Long, Party> partyById = partyRepository.findByPartyIdIn(partyIds).stream()
        .collect(Collectors.toMap(Party::getPartyId, Function.identity()));
    Map<String, CrmOrderRef> orderByNo = orderNos.isEmpty()
        ? Map.of()
        : orderRefRepository.findByOrderNoIn(orderNos).stream()
            .collect(Collectors.toMap(CrmOrderRef::getOrderNo, Function.identity()));

    return PageResult.map(ticketPage,
        t -> toTicketDto(t, partyById.get(t.getPartyId()), orderByNo.get(t.getRelatedOrderNo())));
  }

  @Transactional(readOnly = true)
  public PageResult<CrmOrderRef> listCqrsOrderRefs(int page, int size) {
    return PageResult.from(orderRefRepository.findAll(PageResult.pageRequest(page, size)));
  }

  private void publishPartyOutbox(Party party) {
    outboxPublisher.publish("PARTY", String.valueOf(party.getPartyId()), EventTopics.PARTY_EVENTS,
        new PartyUpsertedPayload(
            party.getPartyId(),
            party.getPartyName(),
            PiiMaskingUtils.maskPhone(party.getPhoneNumber()),
            party.getStatus()));
  }

  private void publishAccountOutbox(BillingAccount account) {
    outboxPublisher.publish("BILLING_ACCOUNT", String.valueOf(account.getAccountId()), EventTopics.PARTY_EVENTS,
        new PartyAccountUpsertedPayload(
            account.getAccountId(),
            account.getPartyId(),
            account.getAccountName(),
            account.getAccountType(),
            account.getConsolidatedYn()));
  }

  private PartyDto toPartyDto(Party party) {
    return new PartyDto(
        party.getPartyId(),
        party.getPartyType(),
        party.getPartyName(),
        party.getMaskedIdNo(),
        PiiMaskingUtils.maskPhone(party.getPhoneNumber()),
        party.getStatus(),
        "ACTIVE".equalsIgnoreCase(party.getStatus()),
        party.getPseudonymKey(),
        party.getCustomerSegment(),
        party.getMonthlyDataGb()
    );
  }

  private BillingAccountDto toAccountDto(BillingAccount acct) {
    return new BillingAccountDto(
        acct.getAccountId(),
        acct.getPartyId(),
        acct.getAccountName(),
        acct.getAccountType(),
        acct.getBillingCycleDay(),
        "Y".equalsIgnoreCase(acct.getConsolidatedYn())
    );
  }

  private TicketDto toTicketDto(CrmTicket ticket, Party party, CrmOrderRef orderRef) {
    return new TicketDto(
        ticket.getTicketId(),
        ticket.getPartyId(),
        party != null ? party.getPartyName() : "UNKNOWN",
        party != null ? PiiMaskingUtils.maskPhone(party.getPhoneNumber()) : "",
        ticket.getRelatedOrderNo(),
        orderRef != null ? orderRef.getOrderStatus() : null,
        ticket.getCategory(),
        ticket.getStatus(),
        ticket.getSummary(),
        ticket.getCreatedAt()
    );
  }

  public record CreatePartyCmd(
      String partyType,
      String partyName,
      String identifierNo,
      String phoneNumber,
      String customerSegment,
      int monthlyDataGb
  ) {
    public CreatePartyCmd(String partyType, String partyName, String identifierNo, String phoneNumber) {
      this(partyType, partyName, identifierNo, phoneNumber,
          "ORGANIZATION".equalsIgnoreCase(partyType) ? "B2B_ENTERPRISE" : "GENERAL", 35);
    }
  }

  public record CreateBillingAccountCmd(
      String accountName, String accountType, int billingCycleDay, boolean consolidated
  ) {}

  public record CreateTicketCmd(Long partyId, String relatedOrderNo, String category, String summary) {}

  public record PartyDto(
      Long partyId,
      String partyType,
      String partyName,
      String maskedIdNo,
      String maskedPhone,
      String status,
      boolean active,
      String pseudonymKey,
      String customerSegment,
      int monthlyDataGb
  ) {}

  public record BillingAccountDto(
      Long accountId,
      Long partyId,
      String accountName,
      String accountType,
      int billingCycleDay,
      boolean consolidated
  ) {}

  public record AiPlanRecommendationView(
      Long partyId,
      String pseudonymKey,
      String modelProvider,
      String sanitizedContextSummary,
      List<PlanRecommendation> recommendations
  ) {}

  public record AiTicketAssistView(
      Long ticketId,
      String pseudonymKey,
      String modelProvider,
      String scrubbedSummary,
      TicketAssistResult assistResult
  ) {}

  public record CommonCodeDto(String codeGroup, String codeValue, String codeName, Integer sortOrder) {}

  public record TicketDto(
      Long ticketId,
      Long partyId,
      String partyName,
      String maskedPhone,
      String relatedOrderNo,
      String relatedOrderStatus,
      String category,
      String status,
      String summary,
      LocalDateTime createdAt
  ) {}
}
