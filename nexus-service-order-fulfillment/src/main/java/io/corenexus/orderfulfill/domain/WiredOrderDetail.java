package io.corenexus.orderfulfill.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

@Getter
@Entity
@Table(name = "wired_order_detail")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WiredOrderDetail implements Persistable<String> {

  @Id
  @Column(name = "order_no", length = 40)
  private String orderNo;

  @Column(name = "install_zip", nullable = false, length = 10)
  private String installZip;

  @Column(name = "install_address", nullable = false, length = 255)
  private String installAddress;

  @Column(name = "preferred_date", nullable = false)
  private LocalDate preferredDate;

  @Column(name = "cpe_model_code", nullable = false, length = 40)
  private String cpeModelCode;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "line_check_pass", nullable = false, length = 1, columnDefinition = "char(1)")
  private String lineCheckPass;

  @Transient
  private boolean newEntity = true;

  public WiredOrderDetail(
      String orderNo,
      String installZip,
      String installAddress,
      LocalDate preferredDate,
      String cpeModelCode,
      boolean lineCheckPassed
  ) {
    this.orderNo = orderNo;
    this.installZip = installZip;
    this.installAddress = installAddress;
    this.preferredDate = preferredDate;
    this.cpeModelCode = cpeModelCode;
    this.lineCheckPass = lineCheckPassed ? "Y" : "N";
  }

  @Override
  public String getId() {
    return orderNo;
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
