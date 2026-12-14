package io.corenexus.core.messaging;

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
 * Dead Letter Event storage supporting operator inspection and replay recovery.
 */
@Getter
@Entity
@Table(name = "dead_letter_event")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeadLetterEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "dlq_id")
  private Long dlqId;

  @Column(name = "original_event_id", nullable = false, length = 64)
  private String originalEventId;

  @Column(name = "topic_name", nullable = false, length = 100)
  private String topicName;

  @Column(name = "partition_key", nullable = false, length = 60)
  private String partitionKey;

  @Column(name = "event_type", nullable = false, length = 80)
  private String eventType;

  @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
  private String payloadJson;

  @Column(name = "error_message", nullable = false, length = 500)
  private String errorMessage;

  @Column(name = "dlq_status", nullable = false, length = 20)
  private String dlqStatus;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Column(name = "resolved_at")
  private LocalDateTime resolvedAt;

  public DeadLetterEvent(
      String originalEventId,
      String topicName,
      String partitionKey,
      String eventType,
      String payloadJson,
      String errorMessage
  ) {
    this.originalEventId = originalEventId;
    this.topicName = topicName;
    this.partitionKey = partitionKey;
    this.eventType = eventType;
    this.payloadJson = payloadJson;
    this.errorMessage = errorMessage != null && errorMessage.length() > 480
        ? errorMessage.substring(0, 480)
        : (errorMessage == null ? "Unknown error" : errorMessage);
    this.dlqStatus = "OPEN";
    this.createdAt = LocalDateTime.now();
  }

  public void markResolved() {
    this.dlqStatus = "RESOLVED";
    this.resolvedAt = LocalDateTime.now();
  }

  public void markRetriedFailed(String latestError) {
    this.dlqStatus = "OPEN";
    this.errorMessage = latestError != null && latestError.length() > 480
        ? latestError.substring(0, 480)
        : (latestError == null ? "Replay failed" : latestError);
  }
}
