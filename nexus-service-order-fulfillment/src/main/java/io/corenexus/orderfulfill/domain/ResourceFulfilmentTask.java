package io.corenexus.orderfulfill.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "resource_fulfilment_task")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ResourceFulfilmentTask {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "task_id")
  private Long taskId;

  @Column(name = "service_order_no", nullable = false, length = 40)
  private String serviceOrderNo;

  @Column(name = "fulfilment_type", nullable = false, length = 20)
  private String fulfilmentType;

  @Column(name = "resource_id", length = 60)
  private String resourceId;

  @Column(name = "task_status", nullable = false, length = 20)
  private String taskStatus;

  @Column(name = "engineer_memo", length = 300)
  private String engineerMemo;

  @Column(name = "updated_at", nullable = false)
  private LocalDateTime updatedAt;

  public ResourceFulfilmentTask(
      String serviceOrderNo,
      String fulfilmentType,
      String resourceId,
      String taskStatus,
      String engineerMemo
  ) {
    this.serviceOrderNo = serviceOrderNo;
    this.fulfilmentType = fulfilmentType;
    this.resourceId = resourceId;
    this.taskStatus = taskStatus;
    this.engineerMemo = engineerMemo;
    this.updatedAt = LocalDateTime.now();
  }

  public void updateTaskStatus(String nextStatus, String memo) {
    this.taskStatus = nextStatus;
    this.engineerMemo = memo;
    this.updatedAt = LocalDateTime.now();
  }
}
