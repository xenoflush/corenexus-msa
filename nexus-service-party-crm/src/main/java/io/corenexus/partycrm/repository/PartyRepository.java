package io.corenexus.partycrm.repository;

import io.corenexus.partycrm.domain.Party;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PartyRepository extends JpaRepository<Party, Long> {

  List<Party> findByPartyIdIn(Collection<Long> partyIds);

  Page<Party> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
