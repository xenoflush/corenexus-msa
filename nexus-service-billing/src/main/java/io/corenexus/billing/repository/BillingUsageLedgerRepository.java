package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingUsageLedger;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingUsageLedgerRepository extends JpaRepository<BillingUsageLedger, String> {

  Page<BillingUsageLedger> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
