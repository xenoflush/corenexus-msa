package io.corenexus.core.messaging;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeadLetterEventRepository extends JpaRepository<DeadLetterEvent, Long> {

  List<DeadLetterEvent> findTop100ByOrderByCreatedAtDesc();

  Page<DeadLetterEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);

  boolean existsByOriginalEventIdAndDlqStatus(String originalEventId, String dlqStatus);
}
