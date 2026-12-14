package io.corenexus.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "epc_product")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EpcProduct implements Persistable<String> {

  @Id
  @Column(name = "product_code", length = 40)
  private String productCode;

  @Column(name = "product_name", nullable = false, length = 120)
  private String productName;

  @Column(name = "line_type", nullable = false, length = 20)
  private String lineType;

  @Column(name = "monthly_fee", nullable = false, precision = 12, scale = 0)
  private BigDecimal monthlyFee;

  @Column(name = "cfs_spec_code", nullable = false, length = 40)
  private String cfsSpecCode;

  @Column(name = "rfs_spec_code", nullable = false, length = 40)
  private String rfsSpecCode;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "active_yn", nullable = false, length = 1, columnDefinition = "char(1)")
  private String activeYn;

  @Column(name = "entity_brand", nullable = false, length = 30)
  private String entityBrand;

  @Column(name = "pricing_model", nullable = false, length = 30)
  private String pricingModel;

  @Column(name = "unit_price", nullable = false, precision = 12, scale = 0)
  private BigDecimal unitPrice;

  @Column(name = "product_version", nullable = false)
  private int productVersion;

  @Column(name = "lifecycle_status", nullable = false, length = 20)
  private String lifecycleStatus;

  @Column(name = "spec_attributes_json", columnDefinition = "TEXT")
  private String specAttributesJson;

  @Transient
  private boolean newEntity = true;

  public EpcProduct(
      String productCode,
      String productName,
      String lineType,
      BigDecimal monthlyFee,
      String cfsSpecCode,
      String rfsSpecCode,
      String activeYn
  ) {
    this(productCode, productName, lineType, monthlyFee, cfsSpecCode, rfsSpecCode, activeYn,
        "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, 1, "PUBLISHED", null);
  }

  public EpcProduct(
      String productCode,
      String productName,
      String lineType,
      BigDecimal monthlyFee,
      String cfsSpecCode,
      String rfsSpecCode,
      String activeYn,
      String entityBrand,
      String pricingModel,
      BigDecimal unitPrice,
      int productVersion,
      String lifecycleStatus,
      String specAttributesJson
  ) {
    this.productCode = productCode;
    this.productName = productName;
    this.lineType = lineType;
    this.monthlyFee = monthlyFee;
    this.cfsSpecCode = cfsSpecCode;
    this.rfsSpecCode = rfsSpecCode;
    this.activeYn = activeYn;
    this.entityBrand = entityBrand == null || entityBrand.isBlank() ? "MOBILE_BRAND" : entityBrand;
    this.pricingModel = pricingModel == null || pricingModel.isBlank() ? "FLAT" : pricingModel;
    this.unitPrice = unitPrice == null ? BigDecimal.ZERO : unitPrice;
    this.productVersion = Math.max(1, productVersion);
    this.lifecycleStatus = lifecycleStatus == null || lifecycleStatus.isBlank() ? "PUBLISHED" : lifecycleStatus;
    this.specAttributesJson = specAttributesJson;
  }

  public boolean isActive() {
    return "Y".equalsIgnoreCase(activeYn);
  }

  public void publish() {
    this.productVersion += 1;
    this.lifecycleStatus = "PUBLISHED";
    this.activeYn = "Y";
  }

  public void retire() {
    this.lifecycleStatus = "RETIRED";
    this.activeYn = "N";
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
