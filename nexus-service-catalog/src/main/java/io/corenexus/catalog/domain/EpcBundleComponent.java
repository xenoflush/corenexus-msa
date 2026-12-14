package io.corenexus.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Defines 1:N component products composing a BUNDLE EPC offering.
 */
@Getter
@Entity
@Table(name = "epc_bundle_component")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EpcBundleComponent {

  @EmbeddedId
  private EpcBundleComponentId id;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "required_yn", nullable = false, length = 1, columnDefinition = "char(1)")
  private String requiredYn;

  public EpcBundleComponent(String bundleProductCode, String componentProductCode, int sortOrder, boolean required) {
    this.id = new EpcBundleComponentId(bundleProductCode, componentProductCode);
    this.sortOrder = sortOrder;
    this.requiredYn = required ? "Y" : "N";
  }

  public boolean isRequired() {
    return "Y".equalsIgnoreCase(requiredYn);
  }
}
