package io.corenexus.billing.web;

import io.corenexus.billing.domain.BillingCharge;
import io.corenexus.billing.domain.BillingUsageLedger;
import io.corenexus.billing.mapper.BillingSettlementMapper.ConsolidatedStatementRow;
import io.corenexus.billing.mapper.BillingSettlementMapper.PartnerSettlementRow;
import io.corenexus.billing.service.BillingDomainService;
import io.corenexus.billing.service.BillingDomainService.BillingSummaryView;
import io.corenexus.billing.service.BillingDomainService.CqrsStatusView;
import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.api.PageResult;
import io.corenexus.core.event.NexusEvents.UsageMeteredPayload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;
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
 * REST endpoints for Billing charges, AI/6G metered usage, Partner settlements, and Consolidated accounts.
 */
@RestController
@RequestMapping("/api/v1/billing")
@RequiredArgsConstructor
public class BillingController {

  private final BillingDomainService billingService;

  @GetMapping("/charges")
  public ApiResponse<PageResult<BillingSummaryView>> listCharges(
      @RequestParam(required = false) String billingYm,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(billingService.listBillingDetails(billingYm, page, size));
  }

  @PatchMapping("/charges/{chargeId}/status")
  public ApiResponse<BillingSummaryView> updateStatus(
      @PathVariable Long chargeId,
      @Valid @RequestBody StatusPayload payload
  ) {
    return ApiResponse.ok("청구 상태가 변경되었습니다.",
        billingService.advanceChargeStatus(chargeId, payload.status()));
  }

  @PostMapping("/usage")
  public ApiResponse<BillingUsageLedger> recordUsage(@Valid @RequestBody UsagePayload payload) {
    String usageId = (payload.usageId() == null || payload.usageId().isBlank())
        ? "USG-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase()
        : payload.usageId().trim();
    BillingUsageLedger saved = billingService.recordUsageCharge(new UsageMeteredPayload(
        usageId, payload.orderNo().trim(), payload.partyId(), payload.billingAccountId(),
        payload.metricType(), payload.quantity(), payload.billingYm()));
    return ApiResponse.ok("AI·6G 종량 과금이 산정되었습니다.", saved);
  }

  @GetMapping("/usage")
  public ApiResponse<PageResult<BillingUsageLedger>> listUsage(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(billingService.listUsageCharges(page, size));
  }

  @PostMapping("/bundle-discount")
  public ApiResponse<BillingCharge> applyBundleDiscount(@Valid @RequestBody BundleDiscountPayload payload) {
    return ApiResponse.ok("유무선 결합 교차할인이 반영되었습니다.",
        billingService.applyBundleCrossDiscount(payload.partyId(), payload.orderNo().trim(), payload.billingYm()));
  }

  @GetMapping("/settlements")
  public ApiResponse<PageResult<PartnerSettlementRow>> listSettlements(
      @RequestParam(required = false) String billingYm,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(billingService.listPartnerSettlements(billingYm, page, size));
  }

  @GetMapping("/account-statements")
  public ApiResponse<PageResult<ConsolidatedStatementRow>> listConsolidatedStatements(
      @RequestParam(required = false) String billingYm,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(billingService.listConsolidatedAccountStatements(billingYm, page, size));
  }

  @GetMapping("/cqrs-status")
  public ApiResponse<CqrsStatusView> cqrsStatus() {
    return ApiResponse.ok(billingService.getCqrsSnapshotCounts());
  }

  public record StatusPayload(@NotBlank @Pattern(regexp = "CALCULATED|INVOICED|PAID") String status) {}

  public record UsagePayload(
      @Size(max = 64) String usageId,
      @NotBlank @Size(max = 40) String orderNo,
      @NotNull @Positive Long partyId,
      @Positive Long billingAccountId,
      @NotBlank @Pattern(regexp = "AI_TOKEN|SLICE_6G_GB|MEDIA_VOD") String metricType,
      @NotNull @DecimalMin("1") BigDecimal quantity,
      @Size(max = 6) String billingYm
  ) {}

  public record BundleDiscountPayload(
      @NotNull @Positive Long partyId,
      @NotBlank @Size(max = 40) String orderNo,
      @Size(max = 6) String billingYm
  ) {}
}
