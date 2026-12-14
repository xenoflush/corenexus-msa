package io.corenexus.partycrm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Embeddable
@EqualsAndHashCode
@AllArgsConstructor
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SharedCommonCodeId implements Serializable {

  @Column(name = "code_group", nullable = false, length = 50)
  private String codeGroup;

  @Column(name = "code_value", nullable = false, length = 50)
  private String codeValue;
}
