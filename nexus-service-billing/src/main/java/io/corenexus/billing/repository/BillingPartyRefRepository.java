package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingPartyRef;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingPartyRefRepository extends JpaRepository<BillingPartyRef, Long> {}
