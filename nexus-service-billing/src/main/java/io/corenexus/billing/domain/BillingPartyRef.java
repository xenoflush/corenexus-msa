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
@Table(name = "billing_party_ref")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingPartyRef implements Persistable<Long> {

  @Id
  @Column(name = "party_id")
  private Long partyId;

  @Column(name = "party_name", nullable = false, length = 100)
  private String partyName;

  @Column(name = "masked_phone", nullable = false, length = 30)
  private String maskedPhone;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Transient
  private boolean newEntity = true;

  public BillingPartyRef(Long partyId, String partyName, String maskedPhone) {
    this.partyId = partyId;
    this.partyName = partyName;
    this.maskedPhone = maskedPhone;
    this.updatedAt = LocalDateTime.now();
  }

  public void update(String partyName, String maskedPhone) {
    this.partyName = partyName;
    this.maskedPhone = maskedPhone;
    this.updatedAt = LocalDateTime.now();
  }

  @Override
  public Long getId() {
    return partyId;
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
