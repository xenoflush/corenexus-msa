package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingOrderRef;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingOrderRefRepository extends JpaRepository<BillingOrderRef, String> {}
