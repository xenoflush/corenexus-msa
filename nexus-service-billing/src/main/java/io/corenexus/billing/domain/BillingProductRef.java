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
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "billing_product_ref")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingProductRef implements Persistable<String> {

  @Id
  @Column(name = "product_code", length = 40)
  private String productCode;

  @Column(name = "product_name", nullable = false, length = 120)
  private String productName;

  @Column(name = "line_type", nullable = false, length = 20)
  private String lineType;

  @Column(name = "monthly_fee", nullable = false, precision = 12, scale = 0)
  private BigDecimal monthlyFee;

  @Column(name = "entity_brand", nullable = false, length = 30)
  private String entityBrand;

  @Column(name = "pricing_model", nullable = false, length = 30)
  private String pricingModel;

  @Column(name = "unit_price", nullable = false, precision = 12, scale = 0)
  private BigDecimal unitPrice;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Transient
  private boolean newEntity = true;

  public BillingProductRef(String productCode, String productName, String lineType, BigDecimal monthlyFee) {
    this(productCode, productName, lineType, monthlyFee, "MOBILE_BRAND", "FLAT", BigDecimal.ZERO);
  }

  public BillingProductRef(
      String productCode,
      String productName,
      String lineType,
      BigDecimal monthlyFee,
      String entityBrand,
      String pricingModel,
      BigDecimal unitPrice
  ) {
    this.productCode = productCode;
    this.productName = productName;
    this.lineType = lineType;
    this.monthlyFee = monthlyFee;
    this.entityBrand = entityBrand == null || entityBrand.isBlank() ? "MOBILE_BRAND" : entityBrand;
    this.pricingModel = pricingModel == null || pricingModel.isBlank() ? "FLAT" : pricingModel;
    this.unitPrice = unitPrice == null ? BigDecimal.ZERO : unitPrice;
    this.updatedAt = LocalDateTime.now();
  }

  public void update(String productName, String lineType, BigDecimal monthlyFee) {
    update(productName, lineType, monthlyFee, this.entityBrand, this.pricingModel, this.unitPrice);
  }

  public void update(
      String productName,
      String lineType,
      BigDecimal monthlyFee,
      String entityBrand,
      String pricingModel,
      BigDecimal unitPrice
  ) {
    this.productName = productName;
    this.lineType = lineType;
    this.monthlyFee = monthlyFee;
    this.entityBrand = entityBrand == null || entityBrand.isBlank() ? "MOBILE_BRAND" : entityBrand;
    this.pricingModel = pricingModel == null || pricingModel.isBlank() ? "FLAT" : pricingModel;
    this.unitPrice = unitPrice == null ? BigDecimal.ZERO : unitPrice;
    this.updatedAt = LocalDateTime.now();
  }

  @Override
  public String getId() {
    return productCode;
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
