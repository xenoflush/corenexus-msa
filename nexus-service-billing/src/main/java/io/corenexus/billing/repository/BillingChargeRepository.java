package io.corenexus.billing.repository;

import io.corenexus.billing.domain.BillingCharge;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BillingChargeRepository extends JpaRepository<BillingCharge, Long> {

  boolean existsByOrderNoAndChargeType(String orderNo, String chargeType);

  Optional<BillingCharge> findByOrderNoAndChargeType(String orderNo, String chargeType);

  long countByPartyIdAndChargeTypeAndBillingYm(Long partyId, String chargeType, String billingYm);

  @Query("""
      SELECT COUNT(bc)
      FROM BillingCharge bc
      WHERE bc.partyId = :partyId
        AND bc.chargeType = 'INITIAL'
        AND bc.billingYm = :billingYm
        AND NOT EXISTS (
          SELECT 1
          FROM BillingCharge adj
          WHERE adj.orderNo = bc.orderNo
            AND adj.chargeType IN ('CANCEL_ADJUSTMENT', 'CONVERSION_SETTLEMENT')
        )
      """)
  long countActiveInitialLinesByPartyAndYm(
      @Param("partyId") Long partyId,
      @Param("billingYm") String billingYm
  );
}
