package io.corenexus.partycrm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Consolidated Billing Account grouping Mobile, Wireline/Media, and B2B Link orders under a Party.
 */
@Getter
@Entity
@Table(name = "billing_account")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BillingAccount {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "account_id")
  private Long accountId;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "account_name", nullable = false, length = 100)
  private String accountName;

  @Column(name = "account_type", nullable = false, length = 30)
  private String accountType;

  @Column(name = "billing_cycle_day", nullable = false)
  private int billingCycleDay;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "consolidated_yn", nullable = false, length = 1, columnDefinition = "char(1)")
  private String consolidatedYn;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public BillingAccount(Long partyId, String accountName, String accountType, int billingCycleDay, boolean consolidated) {
    this.partyId = partyId;
    this.accountName = accountName;
    this.accountType = accountType;
    this.billingCycleDay = Math.min(28, Math.max(1, billingCycleDay));
    this.consolidatedYn = consolidated ? "Y" : "N";
    this.createdAt = LocalDateTime.now();
  }
}
