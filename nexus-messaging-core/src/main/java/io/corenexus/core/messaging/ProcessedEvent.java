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
 * Consumer deduplication ledger preventing duplicate side effects on at-least-once delivery.
 */
@Getter
@Entity
@Table(name = "processed_event")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProcessedEvent implements Persistable<String> {

  @Id
  @Column(name = "event_id", length = 64)
  private String eventId;

  @Column(name = "consumer_group", nullable = false, length = 80)
  private String consumerGroup;

  @Column(name = "event_type", nullable = false, length = 80)
  private String eventType;

  @Column(name = "processed_at", nullable = false)
  private LocalDateTime processedAt;

  @Transient
  private boolean newEntity = true;

  public ProcessedEvent(String eventId, String consumerGroup, String eventType) {
    this.eventId = eventId;
    this.consumerGroup = consumerGroup;
    this.eventType = eventType;
    this.processedAt = LocalDateTime.now();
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
