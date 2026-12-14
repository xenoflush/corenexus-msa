package io.corenexus.orderfulfill.repository;

import io.corenexus.orderfulfill.domain.NetworkResourcePool;
import io.corenexus.orderfulfill.service.OrderFulfillmentService.ResourcePoolView;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NetworkResourcePoolRepository extends JpaRepository<NetworkResourcePool, String> {

  List<NetworkResourcePool> findByResourceTypeAndAllocStatusOrderByResourceIdAsc(
      String resourceType,
      String allocStatus,
      Pageable pageable
  );

  @Query(value = """
      SELECT resource_id
      FROM network_resource_pool
      WHERE resource_type = :resourceType
        AND alloc_status = 'AVAILABLE'
      ORDER BY resource_id ASC
      FOR UPDATE SKIP LOCKED
      LIMIT 1
      """, nativeQuery = true)
  Optional<String> lockFirstAvailableSkipLocked(@Param("resourceType") String resourceType);

  long countByResourceTypeAndAllocStatus(String resourceType, String allocStatus);

  @Query("""
      SELECT new io.corenexus.orderfulfill.service.OrderFulfillmentService$ResourcePoolView(
        r.resourceId, r.resourceType, r.allocStatus, r.assignedOrderNo)
      FROM NetworkResourcePool r
      ORDER BY r.resourceType ASC, r.resourceId ASC
      """)
  Page<ResourcePoolView> findAllProjected(Pageable pageable);

  @Modifying(flushAutomatically = true)
  @Query("""
      UPDATE NetworkResourcePool r
      SET r.allocStatus = :targetStatus,
          r.assignedOrderNo = :orderNo
      WHERE r.resourceId = :resourceId
        AND r.allocStatus = 'AVAILABLE'
      """)
  int claimIfAvailable(
      @Param("resourceId") String resourceId,
      @Param("targetStatus") String targetStatus,
      @Param("orderNo") String orderNo
  );

  @Modifying(flushAutomatically = true)
  @Query("""
      UPDATE NetworkResourcePool r
      SET r.allocStatus = 'ASSIGNED'
      WHERE r.resourceId = :resourceId
        AND r.allocStatus = 'RESERVED'
      """)
  int confirmReservedResource(@Param("resourceId") String resourceId);

  @Modifying(flushAutomatically = true)
  @Query("""
      UPDATE NetworkResourcePool r
      SET r.allocStatus = 'AVAILABLE',
          r.assignedOrderNo = NULL
      WHERE r.resourceId = :resourceId
        AND r.allocStatus IN ('RESERVED', 'ASSIGNED')
      """)
  int releaseResource(@Param("resourceId") String resourceId);

  @Modifying(flushAutomatically = true)
  @Query("""
      UPDATE NetworkResourcePool r
      SET r.assignedOrderNo = :newOrderNo
      WHERE r.resourceId = :resourceId
        AND r.allocStatus IN ('RESERVED', 'ASSIGNED')
      """)
  int reassignOrderNo(
      @Param("resourceId") String resourceId,
      @Param("newOrderNo") String newOrderNo
  );
}
