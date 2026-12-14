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

/**
 * Audit trail verifying only anonymized pseudonym context left On-Premise toward AI advisors.
 */
@Getter
@Entity
@Table(name = "ai_recommendation_audit")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AiRecommendationAudit {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "audit_id")
  private Long auditId;

  @Column(name = "pseudonym_key", nullable = false, length = 64)
  private String pseudonymKey;

  @Column(name = "request_type", nullable = false, length = 30)
  private String requestType;

  @Column(name = "sanitized_context", nullable = false, length = 500)
  private String sanitizedContext;

  @Column(name = "recommended_codes", nullable = false, length = 300)
  private String recommendedCodes;

  @Column(name = "model_provider", nullable = false, length = 40)
  private String modelProvider;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public AiRecommendationAudit(
      String pseudonymKey,
      String requestType,
      String sanitizedContext,
      String recommendedCodes,
      String modelProvider
  ) {
    this.pseudonymKey = pseudonymKey;
    this.requestType = requestType;
    this.sanitizedContext = sanitizedContext.length() > 490 ? sanitizedContext.substring(0, 490) : sanitizedContext;
    this.recommendedCodes = recommendedCodes.length() > 290 ? recommendedCodes.substring(0, 290) : recommendedCodes;
    this.modelProvider = modelProvider;
    this.createdAt = LocalDateTime.now();
  }
}
