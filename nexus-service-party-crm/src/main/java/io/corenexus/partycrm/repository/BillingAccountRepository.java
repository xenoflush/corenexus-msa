package io.corenexus.partycrm.repository;

import io.corenexus.partycrm.domain.BillingAccount;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BillingAccountRepository extends JpaRepository<BillingAccount, Long> {

  List<BillingAccount> findByPartyIdOrderByAccountIdAsc(Long partyId);
}
