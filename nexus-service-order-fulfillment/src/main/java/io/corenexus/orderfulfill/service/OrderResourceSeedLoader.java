package io.corenexus.orderfulfill.service;

import io.corenexus.orderfulfill.repository.NetworkResourcePoolRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotently ensures baseline Wireless, Wired, Media STB, 6G Slice, and AI Entitlement resources exist.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class OrderResourceSeedLoader implements ApplicationRunner {

  private final NetworkResourcePoolRepository resourcePoolRepository;
  private final OrderFulfillmentService orderFulfillmentService;

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    ensureResource("MSISDN-010-9100-0001", "MSISDN");
    ensureResource("MSISDN-010-9100-0002", "MSISDN");
    ensureResource("MSISDN-010-9100-0003", "MSISDN");
    ensureResource("USIM-898205-0001", "USIM");
    ensureResource("USIM-898205-0002", "USIM");
    ensureResource("PORT-TOWER107-OLT-01", "WIRED_PORT");
    ensureResource("PORT-TOWER107-OLT-02", "WIRED_PORT");
    ensureResource("PORT-TOWER107-OLT-03", "WIRED_PORT");
    ensureResource("CPE-ONT-AX6000-01", "CPE_MODEM");
    ensureResource("MEDIA-STB-UHD-01", "MEDIA_STB");
    ensureResource("MEDIA-STB-UHD-02", "MEDIA_STB");
    ensureResource("SLICE-6G-URLLC-01", "SLICE_6G_ID");
    ensureResource("AI-KEY-ADOT-01", "AI_ENTITLEMENT_KEY");
    ensureResource("AI-KEY-ADOT-02", "AI_ENTITLEMENT_KEY");
    log.info("Order-Fulfillment 네트워크·미디어·AI·6G 자원 풀 확인 완료");
  }

  private void ensureResource(String resourceId, String resourceType) {
    if (!resourcePoolRepository.existsById(resourceId)) {
      orderFulfillmentService.registerResource(resourceId, resourceType);
    }
  }
}
