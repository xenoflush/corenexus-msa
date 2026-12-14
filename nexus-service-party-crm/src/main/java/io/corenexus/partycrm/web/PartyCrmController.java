package io.corenexus.partycrm.web;

import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.api.PageResult;
import io.corenexus.partycrm.domain.AiRecommendationAudit;
import io.corenexus.partycrm.domain.CrmOrderRef;
import io.corenexus.partycrm.service.PartyCrmDomainService;
import io.corenexus.partycrm.service.PartyCrmDomainService.AiPlanRecommendationView;
import io.corenexus.partycrm.service.PartyCrmDomainService.AiTicketAssistView;
import io.corenexus.partycrm.service.PartyCrmDomainService.BillingAccountDto;
import io.corenexus.partycrm.service.PartyCrmDomainService.CommonCodeDto;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreateBillingAccountCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreatePartyCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreateTicketCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.PartyDto;
import io.corenexus.partycrm.service.PartyCrmDomainService.TicketDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for Party, Consolidated Billing Accounts, CRM tickets, and Zero-PII Cloud AI advisor.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class PartyCrmController {

  private final PartyCrmDomainService service;

  @GetMapping("/parties")
  public ApiResponse<PageResult<PartyDto>> listParties(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(service.listParties(page, size));
  }

  @GetMapping("/parties/{partyId}")
  public ApiResponse<PartyDto> getParty(@PathVariable Long partyId) {
    return ApiResponse.ok(service.getParty(partyId));
  }

  @PostMapping("/parties")
  public ApiResponse<PartyDto> createParty(@Valid @RequestBody PartyPayload payload) {
    int monthlyDataGb = payload.monthlyDataGb() == null ? 35 : payload.monthlyDataGb();
    return ApiResponse.ok("고객이 등록되었습니다.", service.createParty(new CreatePartyCmd(
        payload.partyType(), payload.partyName(), payload.identifierNo(),
        payload.phoneNumber(), payload.customerSegment(), monthlyDataGb)));
  }

  @PatchMapping("/parties/{partyId}/status")
  public ApiResponse<PartyDto> updatePartyStatus(
      @PathVariable Long partyId,
      @Valid @RequestBody PartyStatusPayload payload
  ) {
    return ApiResponse.ok("고객 상태가 변경되었습니다.", service.updatePartyStatus(partyId, payload.status()));
  }

  @GetMapping("/parties/{partyId}/accounts")
  public ApiResponse<List<BillingAccountDto>> listBillingAccounts(@PathVariable Long partyId) {
    return ApiResponse.ok(service.listBillingAccounts(partyId));
  }

  @PostMapping("/parties/{partyId}/accounts")
  public ApiResponse<BillingAccountDto> createBillingAccount(
      @PathVariable Long partyId,
      @Valid @RequestBody BillingAccountPayload payload
  ) {
    return ApiResponse.ok("통합 청구계정이 생성되었습니다.", service.createBillingAccount(partyId,
        new CreateBillingAccountCmd(
            payload.accountName(), payload.accountType(), payload.billingCycleDay(), payload.consolidated())));
  }

  @GetMapping("/crm/parties/{partyId}/ai-recommendations")
  public ApiResponse<AiPlanRecommendationView> recommendPlans(@PathVariable Long partyId) {
    return ApiResponse.ok(service.recommendPlansWithCloudAi(partyId));
  }

  @PostMapping("/crm/tickets/{ticketId}/ai-assist")
  public ApiResponse<AiTicketAssistView> assistTicket(@PathVariable Long ticketId) {
    return ApiResponse.ok("비식별 클라우드 AI 상담 어시스트가 완료되었습니다.",
        service.assistTicketWithCloudAi(ticketId));
  }

  @GetMapping("/crm/ai-audits")
  public ApiResponse<PageResult<AiRecommendationAudit>> listAiAudits(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(service.listAiAudits(page, size));
  }

  @GetMapping("/shared-codes")
  public ApiResponse<List<CommonCodeDto>> listCommonCodes(@RequestParam(required = false) String codeGroup) {
    return ApiResponse.ok(service.listCommonCodes(codeGroup));
  }

  @GetMapping("/crm/tickets")
  public ApiResponse<PageResult<TicketDto>> listTickets(
      @RequestParam(required = false) Long partyId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(service.listTickets(partyId, page, size));
  }

  @PostMapping("/crm/tickets")
  public ApiResponse<TicketDto> createTicket(@Valid @RequestBody TicketPayload payload) {
    return ApiResponse.ok("상담 티켓이 등록되었습니다.", service.createTicket(new CreateTicketCmd(
        payload.partyId(), payload.relatedOrderNo(), payload.category(), payload.summary())));
  }

  @PatchMapping("/crm/tickets/{ticketId}/status")
  public ApiResponse<TicketDto> updateTicketStatus(
      @PathVariable Long ticketId,
      @Valid @RequestBody TicketStatusPayload payload
  ) {
    return ApiResponse.ok("티켓 상태가 변경되었습니다.", service.updateTicketStatus(ticketId, payload.status()));
  }

  @GetMapping("/crm/order-refs")
  public ApiResponse<PageResult<CrmOrderRef>> listOrderRefs(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(service.listCqrsOrderRefs(page, size));
  }

  public record PartyPayload(
      @NotBlank @Pattern(regexp = "INDIVIDUAL|ORGANIZATION") String partyType,
      @NotBlank @Size(min = 1, max = 100) String partyName,
      @NotBlank @Size(min = 6, max = 30) @Pattern(regexp = "^[A-Za-z0-9-]+$") String identifierNo,
      @NotBlank @Size(min = 8, max = 30) @Pattern(regexp = "^[0-9-]+$") String phoneNumber,
      @Pattern(regexp = "GENERAL|VIP_FAMILY|YOUTH_DATA|B2B_ENTERPRISE") String customerSegment,
      @Min(0) @Max(5000) Integer monthlyDataGb
  ) {}

  public record BillingAccountPayload(
      @NotBlank @Size(max = 100) String accountName,
      @NotBlank @Pattern(regexp = "PERSONAL|FAMILY_BUNDLE|B2B_CORP") String accountType,
      @Min(1) @Max(28) int billingCycleDay,
      boolean consolidated
  ) {}

  public record PartyStatusPayload(@NotBlank @Pattern(regexp = "ACTIVE|SUSPENDED|TERMINATED") String status) {}

  public record TicketStatusPayload(@NotBlank @Pattern(regexp = "OPEN|IN_PROGRESS|RESOLVED|CLOSED") String status) {}

  public record TicketPayload(
      @NotNull @Positive Long partyId,
      @Size(max = 40) String relatedOrderNo,
      @NotBlank @Pattern(regexp = "INQUIRY|COMPLAINT|RETENTION") String category,
      @NotBlank @Size(max = 300) String summary
  ) {}
}
