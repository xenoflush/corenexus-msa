package io.corenexus.catalog.repository;

import io.corenexus.catalog.domain.PartnerPolicy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PartnerPolicyRepository extends JpaRepository<PartnerPolicy, String> {

  Page<PartnerPolicy> findAllByOrderByPartnerCodeAsc(Pageable pageable);
}
