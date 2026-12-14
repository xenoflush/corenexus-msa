package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingProductRef;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingProductRefRepository extends JpaRepository<BillingProductRef, String> {}
