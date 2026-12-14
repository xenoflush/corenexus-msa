package io.corenexus.orderfulfill.repository;

import io.corenexus.orderfulfill.domain.ProductOrder;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductOrderRepository extends JpaRepository<ProductOrder, String> {

  Optional<ProductOrder> findByIdempotencyKey(String idempotencyKey);

  Page<ProductOrder> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
