package io.corenexus.partycrm.repository;

import io.corenexus.partycrm.domain.AiRecommendationAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiRecommendationAuditRepository extends JpaRepository<AiRecommendationAudit, Long> {

  Page<AiRecommendationAudit> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
