package io.corenexus.billing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "billing_order_ref")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingOrderRef implements Persistable<String> {

  @Id
  @Column(name = "order_no", length = 40)
  private String orderNo;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "billing_account_id")
  private Long billingAccountId;

  @Column(name = "product_code", nullable = false, length = 40)
  private String productCode;

  @Column(name = "partner_code", length = 40)
  private String partnerCode;

  @Column(name = "order_channel", nullable = false, length = 20)
  private String orderChannel;

  @Column(name = "entity_brand", nullable = false, length = 30)
  private String entityBrand;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Transient
  private boolean newEntity = true;

  public BillingOrderRef(
      String orderNo,
      Long partyId,
      String productCode,
      String partnerCode,
      String orderChannel
  ) {
    this(orderNo, partyId, null, productCode, partnerCode, orderChannel, "MOBILE_BRAND");
  }

  public BillingOrderRef(
      String orderNo,
      Long partyId,
      Long billingAccountId,
      String productCode,
      String partnerCode,
      String orderChannel,
      String entityBrand
  ) {
    this.orderNo = orderNo;
    this.partyId = partyId;
    this.billingAccountId = billingAccountId;
    this.productCode = productCode;
    this.partnerCode = partnerCode;
    this.orderChannel = orderChannel;
    this.entityBrand = entityBrand == null || entityBrand.isBlank() ? "MOBILE_BRAND" : entityBrand;
    this.updatedAt = LocalDateTime.now();
  }

  public void update(String productCode, String partnerCode, String orderChannel) {
    this.productCode = productCode;
    this.partnerCode = partnerCode;
    this.orderChannel = orderChannel;
    this.updatedAt = LocalDateTime.now();
  }

  public void linkAccountAndBrand(Long billingAccountId, String entityBrand) {
    if (billingAccountId != null) {
      this.billingAccountId = billingAccountId;
    }
    if (entityBrand != null && !entityBrand.isBlank()) {
      this.entityBrand = entityBrand;
    }
    this.updatedAt = LocalDateTime.now();
  }

  @Override
  public String getId() {
    return orderNo;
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
