package io.corenexus.billing.service;

import io.corenexus.billing.domain.BillingAccountRef;
import io.corenexus.billing.domain.BillingCharge;
import io.corenexus.billing.domain.BillingOfferingRef;
import io.corenexus.billing.domain.BillingOrderRef;
import io.corenexus.billing.domain.BillingPartnerRef;
import io.corenexus.billing.domain.BillingPartyRef;
import io.corenexus.billing.domain.BillingProductRef;
import io.corenexus.billing.domain.BillingUsageLedger;
import io.corenexus.billing.mapper.BillingSettlementMapper;
import io.corenexus.billing.mapper.BillingSettlementMapper.BillingDetailRow;
import io.corenexus.billing.mapper.BillingSettlementMapper.ConsolidatedStatementRow;
import io.corenexus.billing.mapper.BillingSettlementMapper.PartnerSettlementRow;
import io.corenexus.billing.repository.BillingAccountRefRepository;
import io.corenexus.billing.repository.BillingChargeRepository;
import io.corenexus.billing.repository.BillingOfferingRefRepository;
import io.corenexus.billing.repository.BillingOrderRefRepository;
import io.corenexus.billing.repository.BillingPartnerRefRepository;
import io.corenexus.billing.repository.BillingPartyRefRepository;
import io.corenexus.billing.repository.BillingProductRefRepository;
import io.corenexus.billing.repository.BillingUsageLedgerRepository;
import io.corenexus.core.api.PageResult;
import io.corenexus.core.event.NexusEvents.OfferingUpsertedPayload;
import io.corenexus.core.event.NexusEvents.OrderCancelledPayload;
import io.corenexus.core.event.NexusEvents.OrderConvertedPayload;
import io.corenexus.core.event.NexusEvents.OrderSnapshotPayload;
import io.corenexus.core.event.NexusEvents.PartnerUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartyAccountUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartyUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ProductPublishedPayload;
import io.corenexus.core.event.NexusEvents.ProductUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ServiceActivatedPayload;
import io.corenexus.core.event.NexusEvents.UsageMeteredPayload;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.security.PiiMaskingUtils;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Billing domain service managing CQRS projections, proration, usage metering, and consolidated statements.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BillingDomainService {

  private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
  private static final BigDecimal DEFAULT_BUNDLE_DISCOUNT = new BigDecimal("-6000");
  private static final DateTimeFormatter YM_FMT = DateTimeFormatter.ofPattern("yyyyMM");

  private final BillingChargeRepository chargeRepository;
  private final BillingUsageLedgerRepository usageLedgerRepository;
  private final BillingAccountRefRepository accountRefRepository;
  private final BillingPartyRefRepository partyRefRepository;
  private final BillingProductRefRepository productRefRepository;
  private final BillingOfferingRefRepository offeringRefRepository;
  private final BillingPartnerRefRepository partnerRefRepository;
  private final BillingOrderRefRepository orderRefRepository;
  private final BillingSettlementMapper settlementMapper;

  @Transactional
  public void upsertPartyRef(PartyUpsertedPayload payload) {
    BillingPartyRef ref = partyRefRepository.findById(payload.partyId())
        .orElseGet(() -> new BillingPartyRef(payload.partyId(), payload.partyName(), payload.maskedPhone()));
    ref.update(payload.partyName(), payload.maskedPhone());
    partyRefRepository.save(ref);
  }

  @Transactional
  public void upsertBillingAccountRef(PartyAccountUpsertedPayload payload) {
    BillingAccountRef ref = accountRefRepository.findById(payload.accountId())
        .orElseGet(() -> new BillingAccountRef(
            payload.accountId(), payload.partyId(), payload.accountName(),
            payload.accountType(), payload.consolidatedYn()));
    ref.update(payload.accountName(), payload.accountType(), payload.consolidatedYn());
    accountRefRepository.save(ref);
  }

  @Transactional
  public void upsertProductRef(ProductUpsertedPayload payload) {
    BillingProductRef ref = productRefRepository.findById(payload.productCode())
        .orElseGet(() -> new BillingProductRef(
            payload.productCode(), payload.productName(), payload.lineType(), payload.monthlyFee()));
    ref.update(payload.productName(), payload.lineType(), payload.monthlyFee());
    productRefRepository.save(ref);
  }

  @Transactional
  public void upsertPublishedProductRef(ProductPublishedPayload payload) {
    BillingProductRef ref = productRefRepository.findById(payload.productCode())
        .orElseGet(() -> new BillingProductRef(
            payload.productCode(), payload.productName(), payload.lineType(), payload.monthlyFee(),
            payload.entityBrand(), payload.pricingModel(), payload.unitPrice()));
    ref.update(payload.productName(), payload.lineType(), payload.monthlyFee(),
        payload.entityBrand(), payload.pricingModel(), payload.unitPrice());
    productRefRepository.save(ref);
  }

  @Transactional
  public void upsertOfferingRef(OfferingUpsertedPayload payload) {
    BillingOfferingRef ref = offeringRefRepository.findById(payload.offeringCode())
        .orElseGet(() -> new BillingOfferingRef(
            payload.offeringCode(), payload.targetProductCode(),
            payload.discountRate(), payload.validFrom(), payload.validTo()));
    ref.update(payload.targetProductCode(), payload.discountRate(), payload.validFrom(), payload.validTo());
    offeringRefRepository.save(ref);
  }

  @Transactional
  public void upsertPartnerRef(PartnerUpsertedPayload payload) {
    BillingPartnerRef ref = partnerRefRepository.findById(payload.partnerCode())
        .orElseGet(() -> new BillingPartnerRef(
            payload.partnerCode(), payload.partnerName(), payload.channelType(), payload.commissionRate()));
    ref.update(payload.partnerName(), payload.channelType(), payload.commissionRate());
    partnerRefRepository.save(ref);
  }

  @Transactional
  public void upsertOrderRef(OrderSnapshotPayload payload) {
    BillingOrderRef ref = orderRefRepository.findById(payload.orderNo())
        .orElseGet(() -> new BillingOrderRef(
            payload.orderNo(), payload.partyId(), payload.productCode(),
            payload.partnerCode(), payload.orderChannel()));
    ref.update(payload.productCode(), payload.partnerCode(), payload.orderChannel());
    String brand = productRefRepository.findById(payload.productCode())
        .map(BillingProductRef::getEntityBrand)
        .orElse("MOBILE_BRAND");
    Long accountId = payload.billingAccountId() != null
        ? payload.billingAccountId()
        : (ref.getBillingAccountId() != null
            ? ref.getBillingAccountId()
            : accountRefRepository.findFirstByPartyIdOrderByAccountIdAsc(payload.partyId())
                .map(BillingAccountRef::getAccountId)
                .orElse(null));
    ref.linkAccountAndBrand(accountId, brand);
    orderRefRepository.save(ref);
  }

  @Transactional
  public BillingCharge recordInitialCharge(ServiceActivatedPayload payload) {
    if (chargeRepository.existsByOrderNoAndChargeType(payload.productOrderNo(), "INITIAL")) {
      throw new BusinessException(ErrorCode.DUPLICATE_BILLING_CHARGE,
          "이미 과금이 산정된 주문입니다: " + payload.productOrderNo());
    }

    BillingProductRef product = productRefRepository.findById(payload.productCode())
        .orElseThrow(() -> new BusinessException(
            ErrorCode.RESOURCE_NOT_FOUND,
            "CQRS 상품 스냅샷이 동기화되지 않았습니다: " + payload.productCode()));

    LocalDate activatedDate = payload.activatedDate() == null ? LocalDate.now() : payload.activatedDate();
    BigDecimal discountRate = resolveDiscountRate(payload.offeringCode(), payload.productCode(), activatedDate);
    BigDecimal commissionRate = resolveCommissionRate(payload.partnerCode());

    ChargeBreakdown breakdown = computeProratedBreakdown(
        product.getMonthlyFee(), discountRate, commissionRate, activatedDate);

    Long accountId = resolveAccountId(payload.productOrderNo(), payload.partyId(), payload.billingAccountId());

    BillingCharge saved = chargeRepository.saveAndFlush(new BillingCharge(
        payload.partyId(),
        accountId,
        payload.productOrderNo(),
        "INITIAL",
        product.getEntityBrand(),
        activatedDate.format(YM_FMT),
        breakdown.baseAmount(),
        breakdown.discountAmount(),
        breakdown.proratedAmount(),
        breakdown.partnerCommission()
    ));
    log.info("CQRS 기반 초기 과금 생성 - orderNo: {}, brand: {}, accountId: {}, prorated: {}",
        saved.getOrderNo(), saved.getEntityBrand(), saved.getBillingAccountId(), saved.getProratedAmount());
    return saved;
  }

  @Transactional
  public BillingUsageLedger recordUsageCharge(UsageMeteredPayload payload) {
    if (usageLedgerRepository.existsById(payload.usageId())) {
      return usageLedgerRepository.findById(payload.usageId()).orElseThrow();
    }
    if (payload.quantity() == null || payload.quantity().compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "사용량은 0보다 커야 합니다.");
    }
    BillingOrderRef orderRef = orderRefRepository.findById(payload.orderNo())
        .orElseThrow(() -> new BusinessException(
            ErrorCode.RESOURCE_NOT_FOUND, "사용량 과금 대상 주문 스냅샷이 없습니다: " + payload.orderNo()));
    if (!orderRef.getPartyId().equals(payload.partyId())) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "주문의 소유 고객과 요청 고객이 일치하지 않습니다.");
    }
    BillingProductRef product = productRefRepository.findById(orderRef.getProductCode())
        .orElseThrow(() -> new BusinessException(
            ErrorCode.RESOURCE_NOT_FOUND, "상품 스냅샷이 동기화되지 않았습니다: " + orderRef.getProductCode()));

    BigDecimal unitPrice = product.getUnitPrice().compareTo(BigDecimal.ZERO) > 0
        ? product.getUnitPrice()
        : new BigDecimal("10");
    BigDecimal chargeAmount = payload.quantity().multiply(unitPrice).setScale(0, RoundingMode.HALF_UP);
    Long accountId = resolveAccountId(payload.orderNo(), payload.partyId(), payload.billingAccountId());
    String billingYm = (payload.billingYm() == null || payload.billingYm().isBlank())
        ? LocalDate.now().format(YM_FMT)
        : payload.billingYm().trim();

    BillingUsageLedger saved = usageLedgerRepository.saveAndFlush(new BillingUsageLedger(
        payload.usageId(),
        payload.orderNo(),
        payload.partyId(),
        accountId,
        product.getEntityBrand(),
        payload.metricType(),
        payload.quantity(),
        unitPrice,
        chargeAmount,
        billingYm
    ));
    log.info("AI/6G 종량 과금 원장 기록 - usageId: {}, orderNo: {}, amount: {}",
        saved.getUsageId(), saved.getOrderNo(), saved.getChargeAmount());
    return saved;
  }

  @Transactional
  public BillingCharge applyBundleCrossDiscount(Long partyId, String orderNo, String billingYm) {
    if (chargeRepository.existsByOrderNoAndChargeType(orderNo, "BUNDLE_CROSS_DISCOUNT")) {
      return chargeRepository.findByOrderNoAndChargeType(orderNo, "BUNDLE_CROSS_DISCOUNT").orElseThrow();
    }
    BillingOrderRef orderRef = orderRefRepository.findById(orderNo)
        .orElseThrow(() -> new BusinessException(
            ErrorCode.RESOURCE_NOT_FOUND, "교차할인 대상 주문 스냅샷이 없습니다: " + orderNo));
    if (!orderRef.getPartyId().equals(partyId)) {
      throw new BusinessException(ErrorCode.FORBIDDEN, "주문의 소유 고객과 요청 고객이 일치하지 않습니다.");
    }
    String ym = (billingYm == null || billingYm.isBlank()) ? LocalDate.now().format(YM_FMT) : billingYm.trim();
    long eligibleInitials = chargeRepository.countActiveInitialLinesByPartyAndYm(partyId, ym);
    if (eligibleInitials < 2) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "유무선·미디어 결합 교차할인은 동일 고객의 유효 2회선 이상 유지 시 적용됩니다.");
    }
    Long accountId = resolveAccountId(orderNo, partyId, orderRef.getBillingAccountId());
    BillingCharge discount = chargeRepository.saveAndFlush(new BillingCharge(
        partyId, accountId, orderNo, "BUNDLE_CROSS_DISCOUNT", "MOBILE_BRAND", ym,
        BigDecimal.ZERO, DEFAULT_BUNDLE_DISCOUNT.abs(), DEFAULT_BUNDLE_DISCOUNT, BigDecimal.ZERO));
    log.info("유무선 결합 교차할인 전표 생성 - partyId: {}, orderNo: {}, discount: {}",
        partyId, orderNo, discount.getProratedAmount());
    return discount;
  }

  @Transactional
  public BillingCharge recordConversionSettlement(OrderConvertedPayload payload) {
    if (chargeRepository.existsByOrderNoAndChargeType(payload.sourceOrderNo(), "CONVERSION_SETTLEMENT")) {
      return chargeRepository.findByOrderNoAndChargeType(payload.sourceOrderNo(), "CONVERSION_SETTLEMENT")
          .orElseThrow();
    }
    BillingCharge sourceInitial = chargeRepository.findByOrderNoAndChargeType(payload.sourceOrderNo(), "INITIAL")
        .orElse(null);
    BigDecimal creditAmt = sourceInitial == null
        ? BigDecimal.ZERO
        : sourceInitial.getProratedAmount().divide(new BigDecimal("2"), 0, RoundingMode.HALF_UP).negate();
    LocalDate date = payload.convertedDate() == null ? LocalDate.now() : payload.convertedDate();
    Long accountId = resolveAccountId(payload.newOrderNo(), payload.partyId(), payload.billingAccountId());
    BillingCharge settlement = chargeRepository.saveAndFlush(new BillingCharge(
        payload.partyId(), accountId, payload.sourceOrderNo(), "CONVERSION_SETTLEMENT",
        "WIRELINE_MEDIA_BRAND", date.format(YM_FMT), BigDecimal.ZERO, BigDecimal.ZERO, creditAmt, BigDecimal.ZERO));
    log.info("원스톱 전환 상계 정산 생성 - sourceOrderNo: {}, credit: {}",
        payload.sourceOrderNo(), settlement.getProratedAmount());
    return settlement;
  }

  @Transactional
  public BillingCharge recordCancelAdjustment(OrderCancelledPayload payload) {
    if (chargeRepository.existsByOrderNoAndChargeType(payload.productOrderNo(), "CANCEL_ADJUSTMENT")) {
      return chargeRepository.findByOrderNoAndChargeType(payload.productOrderNo(), "CANCEL_ADJUSTMENT")
          .orElseThrow();
    }
    BillingCharge initial = chargeRepository.findByOrderNoAndChargeType(payload.productOrderNo(), "INITIAL")
        .orElseThrow(() -> new BusinessException(
            ErrorCode.RESOURCE_NOT_FOUND, "취소 조정할 원 과금 내역이 없습니다: " + payload.productOrderNo()));

    LocalDate cancelDate = payload.cancelledDate() == null ? LocalDate.now() : payload.cancelledDate();
    BillingCharge credit = chargeRepository.saveAndFlush(new BillingCharge(
        initial.getPartyId(),
        initial.getBillingAccountId(),
        initial.getOrderNo(),
        "CANCEL_ADJUSTMENT",
        initial.getEntityBrand(),
        cancelDate.format(YM_FMT),
        initial.getBaseAmount().negate(),
        initial.getDiscountAmount().negate(),
        initial.getProratedAmount().negate(),
        initial.getPartnerCommission().negate()
    ));
    log.info("보상 Saga 음수 조정 전표 생성 - orderNo: {}, creditAmount: {}",
        credit.getOrderNo(), credit.getProratedAmount());
    return credit;
  }

  public ChargeBreakdown computeProratedBreakdown(
      BigDecimal monthlyFee,
      BigDecimal discountRate,
      BigDecimal partnerCommissionRate,
      LocalDate activatedDate
  ) {
    BigDecimal safeBase = monthlyFee == null ? BigDecimal.ZERO : monthlyFee.max(BigDecimal.ZERO);
    BigDecimal boundedDiscount = clampRate(discountRate);
    BigDecimal boundedCommission = clampRate(partnerCommissionRate);

    BigDecimal discountAmount = safeBase
        .multiply(boundedDiscount)
        .divide(ONE_HUNDRED, 0, RoundingMode.HALF_UP)
        .min(safeBase);
    BigDecimal netMonthly = safeBase.subtract(discountAmount).max(BigDecimal.ZERO);

    int daysInMonth = activatedDate.lengthOfMonth();
    int activeDays = daysInMonth - activatedDate.getDayOfMonth() + 1;
    BigDecimal proratedAmount = (activeDays == daysInMonth)
        ? netMonthly
        : netMonthly.multiply(BigDecimal.valueOf(activeDays))
            .divide(BigDecimal.valueOf(daysInMonth), 0, RoundingMode.HALF_UP);

    BigDecimal partnerCommission = proratedAmount
        .multiply(boundedCommission)
        .divide(ONE_HUNDRED, 0, RoundingMode.HALF_UP);
    return new ChargeBreakdown(safeBase, discountAmount, proratedAmount, partnerCommission, activeDays, daysInMonth);
  }

  @Transactional
  public BillingSummaryView advanceChargeStatus(Long chargeId, String nextStatus) {
    BillingCharge charge = chargeRepository.findById(chargeId)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "청구 항목을 찾을 수 없습니다."));
    charge.transitionStatus(nextStatus);
    return new BillingSummaryView(
        charge.getChargeId(), charge.getPartyId(), null, null, charge.getOrderNo(),
        charge.getChargeType(), null, null, null, null, null, charge.getBillingYm(),
        charge.getBaseAmount(), charge.getDiscountAmount(), charge.getProratedAmount(),
        charge.getPartnerCommission(), charge.getChargeStatus(), charge.getCreatedAt(),
        charge.getBillingAccountId(), charge.getEntityBrand());
  }

  @Transactional(readOnly = true)
  public PageResult<BillingSummaryView> listBillingDetails(String billingYm, int page, int size) {
    int safePage = PageResult.normalizePage(page);
    int safeSize = PageResult.normalizeSize(size);
    int offset = safePage * safeSize;
    long total = settlementMapper.countMonthlyBillingDetails(billingYm);
    if (total == 0) {
      return PageResult.of(List.of(), safePage, safeSize, 0L);
    }
    List<BillingDetailRow> rows = settlementMapper.selectMonthlyBillingDetails(billingYm, safeSize, offset);
    List<BillingSummaryView> items = rows.stream()
        .map(row -> new BillingSummaryView(
            row.chargeId(), row.partyId(), row.partyName(),
            PiiMaskingUtils.maskPhone(row.phoneNumber()),
            row.orderNo(), row.chargeType(), row.orderChannel(),
            row.productCode(), row.productName(), row.partnerCode(), row.partnerName(),
            row.billingYm(), row.baseAmount(), row.discountAmount(),
            row.proratedAmount(), row.partnerCommission(), row.chargeStatus(), row.createdAt(),
            row.billingAccountId(), row.entityBrand()))
        .toList();
    return PageResult.of(items, safePage, safeSize, total);
  }

  @Transactional(readOnly = true)
  public PageResult<PartnerSettlementRow> listPartnerSettlements(String billingYm, int page, int size) {
    int safePage = PageResult.normalizePage(page);
    int safeSize = PageResult.normalizeSize(size);
    int offset = safePage * safeSize;
    long total = settlementMapper.countPartnerSettlementSummary();
    if (total == 0) {
      return PageResult.of(List.of(), safePage, safeSize, 0L);
    }
    List<PartnerSettlementRow> items = settlementMapper.selectPartnerSettlementSummary(billingYm, safeSize, offset);
    return PageResult.of(items, safePage, safeSize, total);
  }

  @Transactional(readOnly = true)
  public PageResult<ConsolidatedStatementRow> listConsolidatedAccountStatements(String billingYm, int page, int size) {
    int safePage = PageResult.normalizePage(page);
    int safeSize = PageResult.normalizeSize(size);
    int offset = safePage * safeSize;
    long total = settlementMapper.countConsolidatedAccountStatements();
    if (total == 0) {
      return PageResult.of(List.of(), safePage, safeSize, 0L);
    }
    List<ConsolidatedStatementRow> items = settlementMapper.selectConsolidatedAccountStatements(billingYm, safeSize, offset);
    return PageResult.of(items, safePage, safeSize, total);
  }

  @Transactional(readOnly = true)
  public PageResult<BillingUsageLedger> listUsageCharges(int page, int size) {
    return PageResult.from(usageLedgerRepository.findAllByOrderByCreatedAtDesc(PageResult.pageRequest(page, size)));
  }

  @Transactional(readOnly = true)
  public CqrsStatusView getCqrsSnapshotCounts() {
    return new CqrsStatusView(
        partyRefRepository.count(),
        productRefRepository.count(),
        offeringRefRepository.count(),
        partnerRefRepository.count(),
        orderRefRepository.count()
    );
  }

  private Long resolveAccountId(String orderNo, Long partyId, Long explicitAccountId) {
    if (explicitAccountId != null) {
      return explicitAccountId;
    }
    Long fromOrder = orderRefRepository.findById(orderNo)
        .map(BillingOrderRef::getBillingAccountId)
        .orElse(null);
    if (fromOrder != null) {
      return fromOrder;
    }
    return accountRefRepository.findFirstByPartyIdOrderByAccountIdAsc(partyId)
        .map(BillingAccountRef::getAccountId)
        .orElse(null);
  }

  private BigDecimal resolveDiscountRate(String offeringCode, String productCode, LocalDate date) {
    if (offeringCode == null || offeringCode.isBlank()) {
      return BigDecimal.ZERO;
    }
    return offeringRefRepository.findById(offeringCode)
        .filter(o -> o.isApplicable(productCode, date))
        .map(BillingOfferingRef::getDiscountRate)
        .orElse(BigDecimal.ZERO);
  }

  private BigDecimal resolveCommissionRate(String partnerCode) {
    if (partnerCode == null || partnerCode.isBlank()) {
      return BigDecimal.ZERO;
    }
    return partnerRefRepository.findById(partnerCode)
        .map(BillingPartnerRef::getCommissionRate)
        .orElse(BigDecimal.ZERO);
  }

  private BigDecimal clampRate(BigDecimal rate) {
    if (rate == null || rate.compareTo(BigDecimal.ZERO) < 0) {
      return BigDecimal.ZERO;
    }
    return rate.compareTo(ONE_HUNDRED) > 0 ? ONE_HUNDRED : rate;
  }

  public record ChargeBreakdown(
      BigDecimal baseAmount, BigDecimal discountAmount, BigDecimal proratedAmount,
      BigDecimal partnerCommission, int activeDays, int daysInMonth
  ) {}

  public record BillingSummaryView(
      Long chargeId, Long partyId, String partyName, String maskedPhone,
      String orderNo, String chargeType, String orderChannel, String productCode,
      String productName, String partnerCode, String partnerName, String billingYm,
      BigDecimal baseAmount, BigDecimal discountAmount, BigDecimal proratedAmount,
      BigDecimal partnerCommission, String chargeStatus, LocalDateTime createdAt,
      Long billingAccountId, String entityBrand
  ) {}

  public record CqrsStatusView(
      long partyRefCount, long productRefCount, long offeringRefCount,
      long partnerRefCount, long orderRefCount
  ) {}
}
