package io.corenexus.partycrm.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Entity
@Table(name = "shared_common_code")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SharedCommonCode {

  @EmbeddedId
  private SharedCommonCodeId id;

  @Column(name = "code_name", nullable = false, length = 100)
  private String codeName;

  @Column(name = "sort_order", nullable = false)
  private Integer sortOrder;

  @JdbcTypeCode(SqlTypes.CHAR)
  @Column(name = "use_yn", nullable = false, length = 1, columnDefinition = "char(1)")
  private String useYn;

  public SharedCommonCode(String codeGroup, String codeValue, String codeName, int sortOrder) {
    this.id = new SharedCommonCodeId(codeGroup, codeValue);
    this.codeName = codeName;
    this.sortOrder = sortOrder;
    this.useYn = "Y";
  }
}
