package io.corenexus.catalog.repository;

import io.corenexus.catalog.domain.EpcBundleComponent;
import io.corenexus.catalog.domain.EpcBundleComponentId;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EpcBundleComponentRepository extends JpaRepository<EpcBundleComponent, EpcBundleComponentId> {

  List<EpcBundleComponent> findByIdBundleProductCodeOrderBySortOrderAsc(String bundleProductCode);

  List<EpcBundleComponent> findByIdBundleProductCodeInOrderBySortOrderAsc(Collection<String> bundleProductCodes);
}
