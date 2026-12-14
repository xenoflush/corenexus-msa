package io.corenexus.catalog.repository;

import io.corenexus.catalog.domain.MarketingOffering;
import java.time.LocalDate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MarketingOfferingRepository extends JpaRepository<MarketingOffering, String> {

  @Query("""
      SELECT o FROM MarketingOffering o
      WHERE (o.targetProductCode = :productCode OR o.targetProductCode = '*')
        AND :refDate BETWEEN o.validFrom AND o.validTo
      ORDER BY o.discountRate DESC
      """)
  Page<MarketingOffering> findApplicable(
      @Param("productCode") String productCode,
      @Param("refDate") LocalDate referenceDate,
      Pageable pageable
  );

  Page<MarketingOffering> findAllByOrderByOfferingCodeAsc(Pageable pageable);
}
