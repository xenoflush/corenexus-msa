package io.corenexus.core.messaging;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, String> {

  List<OutboxEvent> findTop50ByOutboxStatusOrderByCreatedAtAsc(String outboxStatus);

  List<OutboxEvent> findTop100ByOrderByCreatedAtDesc();

  Page<OutboxEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);

  @Query("""
      SELECT o.eventId
      FROM OutboxEvent o
      WHERE o.outboxStatus = 'PENDING'
         OR (o.outboxStatus = 'PROCESSING' AND o.claimedAt < :staleBefore)
      ORDER BY o.createdAt ASC
      """)
  List<String> findClaimableEventIds(
      @Param("staleBefore") LocalDateTime staleBefore,
      Pageable pageable
  );

  @Modifying(flushAutomatically = true)
  @Query("""
      UPDATE OutboxEvent o
      SET o.outboxStatus = 'PROCESSING',
          o.claimedAt = :now,
          o.lockedBy = :lockedBy
      WHERE o.eventId = :eventId
        AND (o.outboxStatus = 'PENDING' OR (o.outboxStatus = 'PROCESSING' AND o.claimedAt < :staleBefore))
      """)
  int claimForProcessing(
      @Param("eventId") String eventId,
      @Param("lockedBy") String lockedBy,
      @Param("now") LocalDateTime now,
      @Param("staleBefore") LocalDateTime staleBefore
  );
}
