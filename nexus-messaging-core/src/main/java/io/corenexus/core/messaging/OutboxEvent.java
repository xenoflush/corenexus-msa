package io.corenexus.core.messaging;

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
 * Transactional Outbox entity persisted atomically alongside business state changes.
 */
@Getter
@Entity
@Table(name = "outbox_event")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent implements Persistable<String> {

  @Id
  @Column(name = "event_id", length = 64)
  private String eventId;

  @Column(name = "aggregate_type", nullable = false, length = 40)
  private String aggregateType;

  @Column(name = "aggregate_id", nullable = false, length = 60)
  private String aggregateId;

  @Column(name = "topic_name", nullable = false, length = 100)
  private String topicName;

  @Column(name = "event_type", nullable = false, length = 80)
  private String eventType;

  @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
  private String payloadJson;

  @Column(name = "trace_id", length = 64)
  private String traceId;

  @Column(name = "outbox_status", nullable = false, length = 20)
  private String outboxStatus;

  @Column(name = "retry_count", nullable = false)
  private int retryCount;

  @Column(name = "last_error", length = 500)
  private String lastError;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "published_at")
  private LocalDateTime publishedAt;

  @Column(name = "claimed_at")
  private LocalDateTime claimedAt;

  @Column(name = "locked_by", length = 64)
  private String lockedBy;

  @Transient
  private boolean newEntity = true;

  public OutboxEvent(
      String eventId,
      String aggregateType,
      String aggregateId,
      String topicName,
      String eventType,
      String payloadJson,
      String traceId
  ) {
    this.eventId = eventId;
    this.aggregateType = aggregateType;
    this.aggregateId = aggregateId;
    this.topicName = topicName;
    this.eventType = eventType;
    this.payloadJson = payloadJson;
    this.traceId = traceId;
    this.outboxStatus = "PENDING";
    this.retryCount = 0;
    this.createdAt = LocalDateTime.now();
  }

  public void markProcessing(String lockedBy, LocalDateTime now) {
    this.outboxStatus = "PROCESSING";
    this.lockedBy = lockedBy;
    this.claimedAt = now;
  }

  public void markPublished() {
    this.outboxStatus = "PUBLISHED";
    this.lastError = null;
    this.claimedAt = null;
    this.lockedBy = null;
    this.publishedAt = LocalDateTime.now();
  }

  public void recordFailure(String errorMessage, int maxRetries) {
    this.retryCount += 1;
    this.claimedAt = null;
    this.lockedBy = null;
    this.lastError = errorMessage != null && errorMessage.length() > 480
        ? errorMessage.substring(0, 480)
        : errorMessage;
    this.outboxStatus = this.retryCount >= maxRetries ? "DEAD_LETTER" : "PENDING";
  }

  public void resetForReplay() {
    this.outboxStatus = "PENDING";
    this.retryCount = 0;
    this.lastError = null;
    this.claimedAt = null;
    this.lockedBy = null;
  }

  @Override
  public String getId() {
    return eventId;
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
