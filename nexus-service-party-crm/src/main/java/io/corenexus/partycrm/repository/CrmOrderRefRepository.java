package io.corenexus.partycrm.repository;

import io.corenexus.partycrm.domain.CrmOrderRef;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CrmOrderRefRepository extends JpaRepository<CrmOrderRef, String> {

  List<CrmOrderRef> findByOrderNoIn(Collection<String> orderNos);

  List<CrmOrderRef> findByPartyIdOrderByUpdatedAtDesc(Long partyId);
}
