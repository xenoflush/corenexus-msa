package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingCharge;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingChargeRepository extends JpaRepository<BillingCharge, Long> {

  boolean existsByOrderNoAndChargeType(String orderNo, String chargeType);

  Optional<BillingCharge> findByOrderNoAndChargeType(String orderNo, String chargeType);

  long countByPartyIdAndChargeTypeAndBillingYm(Long partyId, String chargeType, String billingYm);
}
