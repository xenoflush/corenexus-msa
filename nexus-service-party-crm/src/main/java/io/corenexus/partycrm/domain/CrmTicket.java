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

@Getter
@Entity
@Table(name = "crm_ticket")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CrmTicket {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "ticket_id")
  private Long ticketId;

  @Column(name = "party_id", nullable = false)
  private Long partyId;

  @Column(name = "related_order_no", length = 40)
  private String relatedOrderNo;

  @Column(name = "category", nullable = false, length = 30)
  private String category;

  @Column(name = "status", nullable = false, length = 20)
  private String status;

  @Column(name = "summary", nullable = false, length = 300)
  private String summary;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  public CrmTicket(Long partyId, String relatedOrderNo, String category, String status, String summary) {
    this.partyId = partyId;
    this.relatedOrderNo = relatedOrderNo;
    this.category = category;
    this.status = status;
    this.summary = summary;
    this.createdAt = LocalDateTime.now();
  }

  public void transitionStatus(String nextStatus) {
    this.status = nextStatus;
  }
}
