package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingAccountRef;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingAccountRefRepository extends JpaRepository<BillingAccountRef, Long> {

  Optional<BillingAccountRef> findFirstByPartyIdOrderByAccountIdAsc(Long partyId);
}
