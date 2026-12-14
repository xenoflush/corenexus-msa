package io.corenexus.core.messaging;

import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, String> {

  @Modifying(flushAutomatically = true)
  @Query(value = """
      INSERT INTO processed_event (event_id, consumer_group, event_type, processed_at)
      VALUES (:eventId, :consumerGroup, :eventType, :processedAt)
      ON CONFLICT (event_id) DO NOTHING
      """, nativeQuery = true)
  int tryInsertOnConflictIgnore(
      @Param("eventId") String eventId,
      @Param("consumerGroup") String consumerGroup,
      @Param("eventType") String eventType,
      @Param("processedAt") LocalDateTime processedAt
  );
}
