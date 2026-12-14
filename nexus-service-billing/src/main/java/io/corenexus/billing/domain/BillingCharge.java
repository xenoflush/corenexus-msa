package io.corenexus.billing.domain;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Billing Charge ledger supporting INITIAL prorated charges, cancel credits, and bundle/conversion adjustments.
 */
@Getter
@Entity
@Table(name = "billing_charge")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingCharge {

  private static final Map<String, Set<String>> STATUS_FLOW = Map.of(
      "CALCULATED", Set.of("INVOICED"),
      "INVOICED", Set.of("PAID"),
      "PAID", Set.of()
  );

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "charge_id")
  private Long chargeId;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "billing_account_id")
  private Long billingAccountId;

  @Column(name = "order_no", nullable = false, length = 40)
  private String orderNo;

  @Column(name = "charge_type", nullable = false, length = 30)
  private String chargeType;

  @Column(name = "entity_brand", nullable = false, length = 30)
  private String entityBrand;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "billing_ym", nullable = false, length = 6, columnDefinition = "char(6)")
  private String billingYm;

  @Column(name = "base_amount", nullable = false, precision = 12, scale = 0)
  private BigDecimal baseAmount;

  @Column(name = "discount_amount", nullable = false, precision = 12, scale = 0)
  private BigDecimal discountAmount;

  @Column(name = "prorated_amount", nullable = false, precision = 12, scale = 0)
  private BigDecimal proratedAmount;

  @Column(name = "partner_commission", nullable = false, precision = 12, scale = 0)
  private BigDecimal partnerCommission;

  @Column(name = "charge_status", nullable = false, length = 20)
  private String chargeStatus;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public BillingCharge(
      Long partyId,
      String orderNo,
      String chargeType,
      String billingYm,
      BigDecimal baseAmount,
      BigDecimal discountAmount,
      BigDecimal proratedAmount,
      BigDecimal partnerCommission
  ) {
    this(partyId, null, orderNo, chargeType, "MOBILE_BRAND", billingYm,
        baseAmount, discountAmount, proratedAmount, partnerCommission);
  }

  public BillingCharge(
      Long partyId,
      Long billingAccountId,
      String orderNo,
      String chargeType,
      String entityBrand,
      String billingYm,
      BigDecimal baseAmount,
      BigDecimal discountAmount,
      BigDecimal proratedAmount,
      BigDecimal partnerCommission
  ) {
    this.partyId = partyId;
    this.billingAccountId = billingAccountId;
    this.orderNo = orderNo;
    this.chargeType = chargeType;
    this.entityBrand = (entityBrand == null || entityBrand.isBlank()) ? "MOBILE_BRAND" : entityBrand;
    this.billingYm = billingYm;
    this.baseAmount = baseAmount;
    this.discountAmount = discountAmount;
    this.proratedAmount = proratedAmount;
    this.partnerCommission = partnerCommission;
    this.chargeStatus = "CALCULATED";
    this.createdAt = LocalDateTime.now();
  }

  public void transitionStatus(String nextStatus) {
    if (!STATUS_FLOW.getOrDefault(chargeStatus, Set.of()).contains(nextStatus)) {
      throw new BusinessException(
          ErrorCode.INVALID_STATE_TRANSITION,
          "과금 상태 전이가 불가합니다: " + chargeStatus + " -> " + nextStatus);
    }
    this.chargeStatus = nextStatus;
  }
}
