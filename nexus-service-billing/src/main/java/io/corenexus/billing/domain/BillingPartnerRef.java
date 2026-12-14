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
@Table(name = "billing_partner_ref")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingPartnerRef implements Persistable<String> {

  @Id
  @Column(name = "partner_code", length = 40)
  private String partnerCode;

  @Column(name = "partner_name", nullable = false, length = 100)
  private String partnerName;

  @Column(name = "channel_type", nullable = false, length = 30)
  private String channelType;

  @Column(name = "commission_rate", nullable = false, precision = 5, scale = 2)
  private BigDecimal commissionRate;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Transient
  private boolean newEntity = true;

  public BillingPartnerRef(String partnerCode, String partnerName, String channelType, BigDecimal commissionRate) {
    this.partnerCode = partnerCode;
    this.partnerName = partnerName;
    this.channelType = channelType;
    this.commissionRate = commissionRate;
    this.updatedAt = LocalDateTime.now();
  }

  public void update(String partnerName, String channelType, BigDecimal commissionRate) {
    this.partnerName = partnerName;
    this.channelType = channelType;
    this.commissionRate = commissionRate;
    this.updatedAt = LocalDateTime.now();
  }

  @Override
  public String getId() {
    return partnerCode;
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
