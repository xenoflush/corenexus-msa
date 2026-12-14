package io.corenexus.orderfulfill.repository;

import io.corenexus.orderfulfill.domain.ResourceFulfilmentTask;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResourceFulfilmentTaskRepository extends JpaRepository<ResourceFulfilmentTask, Long> {

  Page<ResourceFulfilmentTask> findAllByOrderByUpdatedAtDesc(Pageable pageable);

  List<ResourceFulfilmentTask> findByServiceOrderNo(String serviceOrderNo);

  List<ResourceFulfilmentTask> findByServiceOrderNoIn(Collection<String> serviceOrderNos);
}
