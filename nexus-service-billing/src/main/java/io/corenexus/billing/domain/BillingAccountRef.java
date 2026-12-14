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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "billing_account_ref")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingAccountRef implements Persistable<Long> {

  @Id
  @Column(name = "account_id")
  private Long accountId;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "account_name", nullable = false, length = 100)
  private String accountName;

  @Column(name = "account_type", nullable = false, length = 30)
  private String accountType;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "consolidated_yn", nullable = false, length = 1, columnDefinition = "char(1)")
  private String consolidatedYn;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  @Transient
  private boolean newEntity = true;

  public BillingAccountRef(Long accountId, Long partyId, String accountName, String accountType, String consolidatedYn) {
    this.accountId = accountId;
    this.partyId = partyId;
    this.accountName = accountName;
    this.accountType = accountType;
    this.consolidatedYn = consolidatedYn;
    this.updatedAt = LocalDateTime.now();
  }

  public void update(String accountName, String accountType, String consolidatedYn) {
    this.accountName = accountName;
    this.accountType = accountType;
    this.consolidatedYn = consolidatedYn;
    this.updatedAt = LocalDateTime.now();
  }

  @Override
  public Long getId() {
    return accountId;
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
