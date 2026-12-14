package io.corenexus.orderfulfill.repository;

import io.corenexus.orderfulfill.domain.ServiceOrder;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ServiceOrderRepository extends JpaRepository<ServiceOrder, String> {

  Optional<ServiceOrder> findByProductOrderNo(String productOrderNo);

  List<ServiceOrder> findByProductOrderNoOrderByServiceOrderNoAsc(String productOrderNo);

  List<ServiceOrder> findByProductOrderNoIn(Collection<String> productOrderNos);
}
