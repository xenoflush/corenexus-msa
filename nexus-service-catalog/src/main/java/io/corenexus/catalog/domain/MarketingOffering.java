package io.corenexus.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "marketing_offering")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MarketingOffering implements Persistable<String> {

  @Id
  @Column(name = "offering_code", length = 40)
  private String offeringCode;

  @Column(name = "offering_name", nullable = false, length = 120)
  private String offeringName;

  @Column(name = "target_product_code", nullable = false, length = 40)
  private String targetProductCode;

  @Column(name = "discount_rate", nullable = false, precision = 5, scale = 2)
  private BigDecimal discountRate;

  @Column(name = "valid_from", nullable = false)
  private LocalDate validFrom;

  @Column(name = "valid_to", nullable = false)
  private LocalDate validTo;

  @Transient
  private boolean newEntity = true;

  public MarketingOffering(
      String offeringCode,
      String offeringName,
      String targetProductCode,
      BigDecimal discountRate,
      LocalDate validFrom,
      LocalDate validTo
  ) {
    this.offeringCode = offeringCode;
    this.offeringName = offeringName;
    this.targetProductCode = targetProductCode;
    this.discountRate = discountRate;
    this.validFrom = validFrom;
    this.validTo = validTo;
  }

  public boolean isApplicableTo(String productCode, LocalDate referenceDate) {
    if (productCode == null || referenceDate == null) {
      return false;
    }
    boolean productMatches = "*".equals(targetProductCode) || targetProductCode.equals(productCode);
    boolean dateInRange = !referenceDate.isBefore(validFrom) && !referenceDate.isAfter(validTo);
    return productMatches && dateInRange;
  }

  @Override
  public String getId() {
    return offeringCode;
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
