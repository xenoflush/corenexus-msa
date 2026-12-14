package io.corenexus.partycrm.repository;

import io.corenexus.partycrm.domain.CrmTicket;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CrmTicketRepository extends JpaRepository<CrmTicket, Long> {

  Page<CrmTicket> findByPartyIdOrderByCreatedAtDesc(Long partyId, Pageable pageable);

  Page<CrmTicket> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
