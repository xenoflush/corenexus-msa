package io.corenexus.catalog.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Embeddable
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EpcBundleComponentId implements Serializable {

  @Column(name = "bundle_product_code", length = 40)
  private String bundleProductCode;

  @Column(name = "component_product_code", length = 40)
  private String componentProductCode;

  public EpcBundleComponentId(String bundleProductCode, String componentProductCode) {
    this.bundleProductCode = bundleProductCode;
    this.componentProductCode = componentProductCode;
  }
}
