package io.corenexus.billing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

/**
 * Metered usage ledger recording AI token consumption and 6G slice SLA usage charges.
 */
@Getter
@Entity
@Table(name = "billing_usage_ledger")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingUsageLedger implements Persistable<String> {

  @Id
  @Column(name = "usage_id", length = 64)
  private String usageId;

  @Column(name = "order_no", nullable = false, length = 40)
  private String orderNo;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "billing_account_id")
  private Long billingAccountId;

  @Column(name = "entity_brand", nullable = false, length = 30)
  private String entityBrand;

  @Column(name = "metric_type", nullable = false, length = 30)
  private String metricType;

  @Column(name = "quantity", nullable = false, precision = 12, scale = 2)
  private BigDecimal quantity;

  @Column(name = "unit_price", nullable = false, precision = 12, scale = 0)
  private BigDecimal unitPrice;

  @Column(name = "charge_amount", nullable = false, precision = 12, scale = 0)
  private BigDecimal chargeAmount;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "billing_ym", nullable = false, length = 6, columnDefinition = "char(6)")
  private String billingYm;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Transient
  private boolean newEntity = true;

  public BillingUsageLedger(
      String usageId,
      String orderNo,
      Long partyId,
      Long billingAccountId,
      String entityBrand,
      String metricType,
      BigDecimal quantity,
      BigDecimal unitPrice,
      BigDecimal chargeAmount,
      String billingYm
  ) {
    this.usageId = usageId;
    this.orderNo = orderNo;
    this.partyId = partyId;
    this.billingAccountId = billingAccountId;
    this.entityBrand = entityBrand == null || entityBrand.isBlank() ? "MOBILE_BRAND" : entityBrand;
    this.metricType = metricType;
    this.quantity = quantity;
    this.unitPrice = unitPrice;
    this.chargeAmount = chargeAmount;
    this.billingYm = billingYm;
    this.createdAt = LocalDateTime.now();
  }

  @Override
  public String getId() {
    return usageId;
  }

  @Override
  public boolean isNew() {
    return newEntity;
  }

  @PostPersist
  @PostLoad
  void markPersisted() {
    this.newEntity = false;
  }
}
