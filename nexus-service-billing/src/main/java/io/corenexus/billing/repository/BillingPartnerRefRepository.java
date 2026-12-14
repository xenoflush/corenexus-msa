package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingPartnerRef;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingPartnerRefRepository extends JpaRepository<BillingPartnerRef, String> {}
