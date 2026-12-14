package io.corenexus.orderfulfill.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
@Table(name = "product_order")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProductOrder implements Persistable<String> {

  @Id
  @Column(name = "order_no", length = 40)
  private String orderNo;

  @Column(name = "idempotency_key", nullable = false, unique = true, length = 64)
  private String idempotencyKey;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "billing_account_id")
  private Long billingAccountId;

  @Column(name = "source_order_no", length = 40)
  private String sourceOrderNo;

  @Column(name = "product_code", nullable = false, length = 40)
  private String productCode;

  @Column(name = "offering_code", length = 40)
  private String offeringCode;

  @Column(name = "partner_code", length = 40)
  private String partnerCode;

  @Column(name = "order_channel", nullable = false, length = 20)
  private String orderChannel;

  @Column(name = "order_type", nullable = false, length = 30)
  private String orderType;

  @Enumerated(EnumType.STRING)
  @Column(name = "order_status", nullable = false, length = 30)
  private ProductOrderStatus orderStatus;

  @Column(name = "failure_reason", length = 300)
  private String failureReason;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Transient
  private boolean newEntity = true;

  public ProductOrder(
      String orderNo,
      String idempotencyKey,
      Long partyId,
      String productCode,
      String offeringCode,
      String partnerCode,
      String orderChannel,
      String orderType
  ) {
    this(orderNo, idempotencyKey, partyId, null, null, productCode, offeringCode, partnerCode, orderChannel, orderType);
  }

  public ProductOrder(
      String orderNo,
      String idempotencyKey,
      Long partyId,
      Long billingAccountId,
      String sourceOrderNo,
      String productCode,
      String offeringCode,
      String partnerCode,
      String orderChannel,
      String orderType
  ) {
    LocalDateTime now = LocalDateTime.now();
    this.orderNo = orderNo;
    this.idempotencyKey = idempotencyKey;
    this.partyId = partyId;
    this.billingAccountId = billingAccountId;
    this.sourceOrderNo = sourceOrderNo;
    this.productCode = productCode;
    this.offeringCode = offeringCode;
    this.partnerCode = partnerCode;
    this.orderChannel = orderChannel;
    this.orderType = orderType;
    this.orderStatus = ProductOrderStatus.ACCEPTED;
    this.createdAt = now;
    this.updatedAt = now;
  }

  public void transitionTo(ProductOrderStatus target, String reason) {
    orderStatus.validateTransition(target);
    this.orderStatus = target;
    this.failureReason = reason;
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
