package io.corenexus.partycrm.service;

import io.corenexus.partycrm.domain.BillingAccount;
import io.corenexus.partycrm.domain.Party;
import io.corenexus.partycrm.domain.SharedCommonCode;
import io.corenexus.partycrm.repository.BillingAccountRepository;
import io.corenexus.partycrm.repository.PartyRepository;
import io.corenexus.partycrm.repository.SharedCommonCodeRepository;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreatePartyCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.CreateTicketCmd;
import io.corenexus.partycrm.service.PartyCrmDomainService.PartyDto;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotently seeds Party, Consolidated Billing Accounts, Shared Common Codes, and sample CRM tickets.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class PartyCrmSeedLoader implements ApplicationRunner {

  private final PartyRepository partyRepository;
  private final BillingAccountRepository billingAccountRepository;
  private final SharedCommonCodeRepository commonCodeRepository;
  private final PartyCrmDomainService service;

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (partyRepository.count() == 0) {
      commonCodeRepository.save(new SharedCommonCode("ORDER_CHANNEL", "WIRELESS", "무선 상품", 1));
      commonCodeRepository.save(new SharedCommonCode("ORDER_CHANNEL", "WIRED", "유선 상품", 2));
      commonCodeRepository.save(new SharedCommonCode("ORDER_CHANNEL", "BUNDLE", "유무선·미디어 결합", 3));
      commonCodeRepository.save(new SharedCommonCode("ORDER_CHANNEL", "AI_SUBSCRIPTION", "AI·구독 서비스", 4));
      commonCodeRepository.save(new SharedCommonCode("ORDER_CHANNEL", "SLICE_6G", "6G 네트워크 슬라이싱", 5));
      commonCodeRepository.save(new SharedCommonCode("NEXUS_MSA_SVC", "GATEWAY", "nexus-gateway (8080)", 1));
      commonCodeRepository.save(new SharedCommonCode("NEXUS_MSA_SVC", "PARTY_CRM", "nexus-service-party-crm (8081)", 2));
      commonCodeRepository.save(new SharedCommonCode("NEXUS_MSA_SVC", "CATALOG", "nexus-service-catalog (8082)", 3));
      commonCodeRepository.save(new SharedCommonCode("NEXUS_MSA_SVC", "ORDER_FULFILL", "nexus-service-order-fulfillment (8083)", 4));
      commonCodeRepository.save(new SharedCommonCode("NEXUS_MSA_SVC", "BILLING", "nexus-service-billing (8084)", 5));

      PartyDto p1 = service.createParty(new CreatePartyCmd(
          "INDIVIDUAL", "김넥서스", "000000-0000001", "010-0000-0001", "VIP_FAMILY", 95));
      PartyDto p2 = service.createParty(new CreatePartyCmd(
          "ORGANIZATION", "(주)을지로테크", "104-81-59201", "02-6400-8200", "B2B_ENTERPRISE", 450));
      service.createTicket(new CreateTicketCmd(p1.partyId(), null, "RETENTION", "5GX 프라임 플러스 요금제 할인 및 결합 혜택 문의"));
      service.createTicket(new CreateTicketCmd(p2.partyId(), null, "INQUIRY", "타워107 기업 유선 1G 및 6G 슬라이싱 설치 안내 요청"));
      log.info("Party-CRM 초기 마스터, 통합 청구계정 및 Outbox 적재 완료");
      return;
    }

    // Backfill pseudonym keys and default billing accounts on existing local DB datasets.
    List<Party> existingParties = partyRepository.findAll();
    for (Party party : existingParties) {
      party.ensurePseudonymKey();
      if (billingAccountRepository.findByPartyIdOrderByAccountIdAsc(party.getPartyId()).isEmpty()) {
        String acctType = "ORGANIZATION".equalsIgnoreCase(party.getPartyType()) ? "B2B_CORP" : "PERSONAL";
        billingAccountRepository.save(new BillingAccount(
            party.getPartyId(),
            "ORGANIZATION".equalsIgnoreCase(party.getPartyType()) ? "법인 통합 청구계정" : "기본 통합 청구계정",
            acctType,
            1,
            true));
      }
    }
  }
}
