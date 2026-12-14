package io.corenexus.partycrm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "party")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Party {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "party_id")
  private Long partyId;

  @Column(name = "party_type", nullable = false, length = 20)
  private String partyType;

  @Column(name = "party_name", nullable = false, length = 100)
  private String partyName;

  @Column(name = "masked_id_no", nullable = false, length = 64)
  private String maskedIdNo;

  @Column(name = "phone_number", nullable = false, length = 30)
  private String phoneNumber;

  @Column(name = "status", nullable = false, length = 20)
  private String status;

  @Column(name = "pseudonym_key", nullable = false, length = 64)
  private String pseudonymKey;

  @Column(name = "customer_segment", nullable = false, length = 30)
  private String customerSegment;

  @Column(name = "monthly_data_gb", nullable = false)
  private int monthlyDataGb;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  public Party(String partyType, String partyName, String maskedIdNo, String phoneNumber, String status) {
    this(partyType, partyName, maskedIdNo, phoneNumber, status,
        "ORGANIZATION".equalsIgnoreCase(partyType) ? "B2B_ENTERPRISE" : "GENERAL", 35);
  }

  public Party(
      String partyType,
      String partyName,
      String maskedIdNo,
      String phoneNumber,
      String status,
      String customerSegment,
      int monthlyDataGb
  ) {
    LocalDateTime now = LocalDateTime.now();
    this.partyType = partyType;
    this.partyName = partyName;
    this.maskedIdNo = maskedIdNo;
    this.phoneNumber = phoneNumber;
    this.status = status;
    this.pseudonymKey = generatePseudonymKey();
    this.customerSegment = (customerSegment == null || customerSegment.isBlank()) ? "GENERAL" : customerSegment;
    this.monthlyDataGb = Math.max(0, monthlyDataGb);
    this.createdAt = now;
    this.updatedAt = now;
  }

  public void changeStatus(String newStatus) {
    this.status = newStatus;
    this.updatedAt = LocalDateTime.now();
  }

  public void ensurePseudonymKey() {
    if (this.pseudonymKey == null || this.pseudonymKey.isBlank() || "ANON-LEGACY".equals(this.pseudonymKey)) {
      this.pseudonymKey = generatePseudonymKey();
    }
  }

  private static String generatePseudonymKey() {
    return "ANON-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
  }
}
