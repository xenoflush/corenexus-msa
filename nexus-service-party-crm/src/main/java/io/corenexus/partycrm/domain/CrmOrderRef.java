package io.corenexus.partycrm.domain;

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

/**
 * Local CQRS Read Model of Orders replicated asynchronously from Order-Fulfillment events.
 */
@Getter
@Entity
@Table(name = "crm_order_ref")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CrmOrderRef implements Persistable<String> {

  @Id
  @Column(name = "order_no", length = 40)
  private String orderNo;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "product_code", nullable = false, length = 40)
  private String productCode;

  @Column(name = "order_channel", nullable = false, length = 20)
  private String orderChannel;

  @Column(name = "order_status", nullable = false, length = 30)
  private String orderStatus;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Transient
  private boolean newEntity = true;

  public CrmOrderRef(
      String orderNo,
      Long partyId,
      String productCode,
      String orderChannel,
      String orderStatus
  ) {
    this.orderNo = orderNo;
    this.partyId = partyId;
    this.productCode = productCode;
    this.orderChannel = orderChannel;
    this.orderStatus = orderStatus;
    this.updatedAt = LocalDateTime.now();
  }

  public void applySnapshot(String productCode, String orderChannel, String orderStatus) {
    this.productCode = productCode;
    this.orderChannel = orderChannel;
    this.orderStatus = orderStatus;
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
