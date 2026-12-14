package io.corenexus.orderfulfill.repository;

import io.corenexus.orderfulfill.domain.WiredOrderDetail;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WiredOrderDetailRepository extends JpaRepository<WiredOrderDetail, String> {

  List<WiredOrderDetail> findByOrderNoIn(Collection<String> orderNos);
}
