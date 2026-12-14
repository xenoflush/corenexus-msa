package io.corenexus.orderfulfill.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "network_resource_pool")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NetworkResourcePool implements Persistable<String> {

  @Id
  @Column(name = "resource_id", length = 60)
  private String resourceId;

  @Column(name = "resource_type", nullable = false, length = 30)
  private String resourceType;

  @Column(name = "alloc_status", nullable = false, length = 20)
  private String allocStatus;

  @Column(name = "assigned_order_no", length = 40)
  private String assignedOrderNo;

  @Transient
  private boolean newEntity = true;

  public NetworkResourcePool(String resourceId, String resourceType, String allocStatus) {
    this.resourceId = resourceId;
    this.resourceType = resourceType;
    this.allocStatus = allocStatus;
  }

  @Override
  public String getId() {
    return resourceId;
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
}
