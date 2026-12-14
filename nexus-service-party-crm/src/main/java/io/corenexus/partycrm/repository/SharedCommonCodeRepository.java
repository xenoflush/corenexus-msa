package io.corenexus.partycrm.repository;

import io.corenexus.partycrm.domain.SharedCommonCode;
import io.corenexus.partycrm.domain.SharedCommonCodeId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SharedCommonCodeRepository extends JpaRepository<SharedCommonCode, SharedCommonCodeId> {

  List<SharedCommonCode> findByIdCodeGroupAndUseYnOrderBySortOrderAsc(String codeGroup, String useYn);

  List<SharedCommonCode> findAllByUseYnOrderByIdCodeGroupAscSortOrderAsc(String useYn);
}
