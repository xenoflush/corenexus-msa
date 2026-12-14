package io.corenexus.catalog.service;

import io.corenexus.catalog.domain.EpcBundleComponentId;
import io.corenexus.catalog.repository.EpcBundleComponentRepository;
import io.corenexus.catalog.repository.EpcProductRepository;
import io.corenexus.catalog.repository.MarketingOfferingRepository;
import io.corenexus.catalog.repository.PartnerPolicyRepository;
import io.corenexus.catalog.service.CatalogDomainService.CreateOfferingCmd;
import io.corenexus.catalog.service.CatalogDomainService.CreatePartnerCmd;
import io.corenexus.catalog.service.CatalogDomainService.CreateProductCmd;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotently seeds EPC (Wireless/Wired/Media/AI/6G/Bundle), Offerings, and Partner masters.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class CatalogSeedLoader implements ApplicationRunner {

  private final EpcProductRepository productRepository;
  private final EpcBundleComponentRepository bundleComponentRepository;
  private final MarketingOfferingRepository offeringRepository;
  private final PartnerPolicyRepository partnerRepository;
  private final CatalogDomainService catalogService;

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    ensureProduct(new CreateProductCmd(
        "5GX-PRIM-01", "5GX 프라임 플러스", "WIRELESS", new BigDecimal("89000"),
        "CFS-5G-VOICE", "RFS-MSISDN-5G", "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED",
        "{\"dataAllowance\":\"UNLIMITED\",\"roamingBenefit\":\"INCLUDED\"}"));
    ensureProduct(new CreateProductCmd(
        "0TEEN-5G-02", "0 청년 5G 다이렉트", "WIRELESS", new BigDecimal("55000"),
        "CFS-5G-DATA", "RFS-USIM-5G", "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED",
        "{\"ageLimit\":34,\"tMembershipVip\":true}"));
    ensureProduct(new CreateProductCmd(
        "GIGA-INTERNET-1G", "Giga 인터넷 라이트 1G", "WIRED", new BigDecimal("44000"),
        "CFS-FTTH-1G", "RFS-PORT-OLT", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED",
        "{\"maxSpeedMbps\":1000}"));
    ensureProduct(new CreateProductCmd(
        "IPTV-UHD-01", "UHD IPTV 셋톱", "MEDIA_IPTV", new BigDecimal("18000"),
        "CFS-IPTV-UHD", "RFS-MEDIA-STB", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED",
        "{\"channels\":257,\"uhdSupport\":true}"));
    ensureProduct(new CreateProductCmd(
        "AI-PRO-SUB", "AI 에이전트 구독", "AI_SUBSCRIPTION", new BigDecimal("14900"),
        "CFS-AI-AGENT", "RFS-AI-KEY", "MOBILE_BRAND", "SUBSCRIPTION", new BigDecimal("10"), "PUBLISHED",
        "{\"aiTokenQuota\":5000,\"excessUnitPrice\":10}"));
    ensureProduct(new CreateProductCmd(
        "6G-SLICE-B2B", "6G B2B 전용 슬라이싱", "SLICE_6G", new BigDecimal("290000"),
        "CFS-6G-URLLC", "RFS-SLICE-6G", "B2B_LINK_BRAND", "USAGE_TIER", new BigDecimal("500"), "PUBLISHED",
        "{\"latencyMs\":2,\"guaranteedBandwidthMbps\":2000}"));
    ensureProduct(new CreateProductCmd(
        "IPTV-GIGA-BUNDLE", "Giga 1G + IPTV 결합 패키지", "BUNDLE", new BigDecimal("56000"),
        "CFS-BUNDLE-TV", "RFS-BUNDLE-MULTI", "WIRELINE_MEDIA_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED",
        "{\"bundleDiscountMonthly\":6000}"));

    ensureBundleComponent("IPTV-GIGA-BUNDLE", "GIGA-INTERNET-1G", 1, true);
    ensureBundleComponent("IPTV-GIGA-BUNDLE", "IPTV-UHD-01", 2, true);

    LocalDate today = LocalDate.now();
    ensureOffering(new CreateOfferingCmd(
        "OFF-5GX-25", "선택약정 25% 요금할인", "5GX-PRIM-01",
        new BigDecimal("25.00"), today.minusMonths(1), today.plusYears(1)));
    ensureOffering(new CreateOfferingCmd(
        "OFF-GIGA-15", "유선 신규 15% 결합프로모션", "GIGA-INTERNET-1G",
        new BigDecimal("15.00"), today.minusMonths(1), today.plusYears(1)));
    ensureOffering(new CreateOfferingCmd(
        "OFF-ALL-10", "NEXUS 차세대 오픈 10% 특별할인", "*",
        new BigDecimal("10.00"), today.minusMonths(1), today.plusYears(1)));

    ensurePartner(new CreatePartnerCmd("PTN-TDIRECT", "다이렉트샵 온라인", "ONLINE", new BigDecimal("5.50")));
    ensurePartner(new CreatePartnerCmd("PTN-EULJIRO", "을지로 공식대리점", "AGENCY", new BigDecimal("8.00")));
    ensurePartner(new CreatePartnerCmd("PTN-AFFILIATE", "제휴 플랫폼 파트너", "AFFILIATE", new BigDecimal("4.00")));

    log.info("Catalog 서비스 마스터(AI·6G·유선·결합 1:N) 동기화 완료");
  }

  private void ensureProduct(CreateProductCmd cmd) {
    if (!productRepository.existsById(cmd.productCode())) {
      catalogService.createProduct(cmd);
    }
  }

  private void ensureBundleComponent(String bundleCode, String compCode, int sortOrder, boolean required) {
    if (!bundleComponentRepository.existsById(new EpcBundleComponentId(bundleCode, compCode))) {
      catalogService.addBundleComponent(bundleCode, compCode, sortOrder, required);
    }
  }

  private void ensureOffering(CreateOfferingCmd cmd) {
    if (!offeringRepository.existsById(cmd.offeringCode())) {
      catalogService.createOffering(cmd);
    }
  }

  private void ensurePartner(CreatePartnerCmd cmd) {
    if (!partnerRepository.existsById(cmd.partnerCode())) {
      catalogService.createPartner(cmd);
    }
  }
}
