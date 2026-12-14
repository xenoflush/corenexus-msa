package io.corenexus.catalog.repository;

import io.corenexus.catalog.domain.EpcProduct;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EpcProductRepository extends JpaRepository<EpcProduct, String> {

  Page<EpcProduct> findByLineTypeOrderByProductCodeAsc(String lineType, Pageable pageable);

  Page<EpcProduct> findAllByOrderByProductCodeAsc(Pageable pageable);
}
