package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingOfferingRef;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingOfferingRefRepository extends JpaRepository<BillingOfferingRef, String> {}
