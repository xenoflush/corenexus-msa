package io.corenexus.orderfulfill.domain;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "service_order")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ServiceOrder implements Persistable<String> {

  @Id
  @Column(name = "service_order_no", length = 40)
  private String serviceOrderNo;

  @Column(name = "product_order_no", nullable = false, length = 40)
  private String productOrderNo;

  @Column(name = "cfs_spec_code", nullable = false, length = 40)
  private String cfsSpecCode;

  @Enumerated(EnumType.STRING)
  @Column(name = "service_status", nullable = false, length = 30)
  private ServiceOrderStatus serviceStatus;

  @Column(name = "created_at", nullable = false)
  private LocalDateTime createdAt;

  @Transient
  private boolean newEntity = true;

  public ServiceOrder(String serviceOrderNo, String productOrderNo, String cfsSpecCode) {
    this.serviceOrderNo = serviceOrderNo;
    this.productOrderNo = productOrderNo;
    this.cfsSpecCode = cfsSpecCode;
    this.serviceStatus = ServiceOrderStatus.PENDING;
    this.createdAt = LocalDateTime.now();
  }

  public void transitionTo(ServiceOrderStatus target) {
    serviceStatus.validateTransition(target);
    this.serviceStatus = target;
  }

  @Override
  public String getId() {
    return serviceOrderNo;
  }

  @Override
  public boolean isNew() {
    return newEntity;
  }

  @PostPersist
  @PostLoad
  void markPersisted() {
    this.newEntity = false;
  }

  public enum ServiceOrderStatus {
    PENDING,
    ALLOCATING,
    ACTIVATED,
    ROLLED_BACK;

    private static final Map<ServiceOrderStatus, Set<ServiceOrderStatus>> TRANSITIONS =
        new EnumMap<>(ServiceOrderStatus.class);

    static {
      TRANSITIONS.put(PENDING, EnumSet.of(ALLOCATING, ROLLED_BACK));
      TRANSITIONS.put(ALLOCATING, EnumSet.of(ACTIVATED, ROLLED_BACK));
      TRANSITIONS.put(ACTIVATED, EnumSet.of(ROLLED_BACK));
      TRANSITIONS.put(ROLLED_BACK, EnumSet.noneOf(ServiceOrderStatus.class));
    }

    public void validateTransition(ServiceOrderStatus target) {
      if (!TRANSITIONS.getOrDefault(this, EnumSet.noneOf(ServiceOrderStatus.class)).contains(target)) {
        throw new BusinessException(
            ErrorCode.INVALID_STATE_TRANSITION,
            "서비스 오더 상태 전이가 불가합니다: " + name() + " -> " + target.name());
      }
    }
  }
}
