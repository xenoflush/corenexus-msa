package io.corenexus.catalog.service;

import io.corenexus.catalog.domain.EpcBundleComponent;
import io.corenexus.catalog.domain.EpcBundleComponentId;
import io.corenexus.catalog.domain.EpcProduct;
import io.corenexus.catalog.domain.MarketingOffering;
import io.corenexus.catalog.domain.PartnerPolicy;
import io.corenexus.catalog.repository.EpcBundleComponentRepository;
import io.corenexus.catalog.repository.EpcProductRepository;
import io.corenexus.catalog.repository.MarketingOfferingRepository;
import io.corenexus.catalog.repository.PartnerPolicyRepository;
import io.corenexus.core.api.PageResult;
import io.corenexus.core.event.EventTopics;
import io.corenexus.core.event.NexusEvents.OfferingUpsertedPayload;
import io.corenexus.core.event.NexusEvents.PartnerUpsertedPayload;
import io.corenexus.core.event.NexusEvents.ProductPublishedPayload;
import io.corenexus.core.event.NexusEvents.ProductUpsertedPayload;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.messaging.OutboxPublisher;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Catalog service persisting multi-business EPC specs, 1:N bundle components, and immediate publish sync.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CatalogDomainService {

  private static final Set<String> ALLOWED_LINE_TYPES =
      Set.of("WIRELESS", "WIRED", "BUNDLE", "MEDIA_IPTV", "AI_SUBSCRIPTION", "SLICE_6G");
  private static final Set<String> ALLOWED_BRANDS =
      Set.of("MOBILE_BRAND", "WIRELINE_MEDIA_BRAND", "B2B_LINK_BRAND");
  private static final Set<String> ALLOWED_PRICING_MODELS =
      Set.of("FLAT", "SUBSCRIPTION", "USAGE_TIER");
  private static final Set<String> ALLOWED_LIFECYCLE =
      Set.of("DRAFT", "PUBLISHED", "RETIRED");
  private static final Set<String> ALLOWED_CHANNELS = Set.of("AGENCY", "ONLINE", "AFFILIATE");
  private static final BigDecimal MAX_COMMISSION = new BigDecimal("50.00");
  private static final BigDecimal MAX_DISCOUNT = new BigDecimal("100.00");

  private final EpcProductRepository productRepository;
  private final EpcBundleComponentRepository bundleComponentRepository;
  private final MarketingOfferingRepository offeringRepository;
  private final PartnerPolicyRepository partnerRepository;
  private final OutboxPublisher outboxPublisher;

  @Transactional(readOnly = true)
  public PageResult<ProductDto> listProducts(String lineType, int page, int size) {
    Pageable pageable = PageResult.pageRequest(page, size);
    Page<EpcProduct> items = (lineType == null || lineType.isBlank())
        ? productRepository.findAllByOrderByProductCodeAsc(pageable)
        : productRepository.findByLineTypeOrderByProductCodeAsc(lineType.toUpperCase(), pageable);

    List<String> bundleCodes = items.getContent().stream()
        .filter(p -> "BUNDLE".equalsIgnoreCase(p.getLineType()))
        .map(EpcProduct::getProductCode)
        .toList();
    Map<String, List<BundleComponentDto>> componentMap = loadBundleComponentsBatch(bundleCodes);

    return PageResult.map(items, p -> toProductDto(p, componentMap.getOrDefault(p.getProductCode(), List.of())));
  }

  @Cacheable(cacheNames = "catalogProducts", key = "#productCode")
  @Transactional(readOnly = true)
  public ProductDto getProduct(String productCode) {
    EpcProduct product = productRepository.findById(productCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_NOT_AVAILABLE, "존재하지 않는 상품입니다: " + productCode));
    List<BundleComponentDto> components = "BUNDLE".equalsIgnoreCase(product.getLineType())
        ? loadBundleComponentsBatch(List.of(productCode)).getOrDefault(productCode, List.of())
        : List.of();
    return toProductDto(product, components);
  }

  @CacheEvict(cacheNames = "catalogProducts", key = "#cmd.productCode()")
  @Transactional
  public ProductDto createProduct(CreateProductCmd cmd) {
    if (!ALLOWED_LINE_TYPES.contains(cmd.lineType())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 상품/회선 유형입니다: " + cmd.lineType());
    }
    String brand = normalize(cmd.entityBrand(), "MOBILE_BRAND");
    String pricing = normalize(cmd.pricingModel(), "FLAT");
    String lifecycle = normalize(cmd.lifecycleStatus(), "PUBLISHED");
    if (!ALLOWED_BRANDS.contains(brand) || !ALLOWED_PRICING_MODELS.contains(pricing)
        || !ALLOWED_LIFECYCLE.contains(lifecycle)) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 사업자/요금제 유형/배포 상태입니다.");
    }
    if (cmd.monthlyFee() == null || cmd.monthlyFee().compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "월정액은 0원 이상이어야 합니다.");
    }
    BigDecimal unitPrice = cmd.unitPrice() == null ? BigDecimal.ZERO : cmd.unitPrice();
    if (unitPrice.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "종량 단가는 0원 이상이어야 합니다.");
    }
    if (productRepository.existsById(cmd.productCode())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "이미 존재하는 상품 코드입니다.");
    }

    String activeYn = "PUBLISHED".equals(lifecycle) ? "Y" : "N";
    EpcProduct saved = productRepository.save(new EpcProduct(
        cmd.productCode(), cmd.productName(), cmd.lineType(), cmd.monthlyFee(),
        cmd.cfsSpecCode(), cmd.rfsSpecCode(), activeYn,
        brand, pricing, unitPrice, 1, lifecycle, cmd.specAttributesJson()));

    publishProductSyncOutbox(saved);
    log.info("EPC 상품 등록 및 Outbox 발행 - productCode: {}, lineType: {}, lifecycle: {}",
        saved.getProductCode(), saved.getLineType(), saved.getLifecycleStatus());
    return toProductDto(saved, List.of());
  }

  @CacheEvict(cacheNames = "catalogProducts", key = "#bundleProductCode")
  @Transactional
  public ProductDto addBundleComponent(String bundleProductCode, String componentProductCode, int sortOrder, boolean required) {
    EpcProduct bundle = productRepository.findById(bundleProductCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "결합 상품을 찾을 수 없습니다."));
    if (!"BUNDLE".equalsIgnoreCase(bundle.getLineType())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "BUNDLE 유형 상품에만 구성품을 매핑할 수 있습니다.");
    }
    if (bundleProductCode.equals(componentProductCode)) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "자기 자신을 구성품으로 등록할 수 없습니다.");
    }
    EpcProduct component = productRepository.findById(componentProductCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "구성 상품이 존재하지 않습니다: " + componentProductCode));
    if ("BUNDLE".equalsIgnoreCase(component.getLineType())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "중첩 BUNDLE 구성품은 허용되지 않습니다.");
    }
    bundleComponentRepository.save(new EpcBundleComponent(bundleProductCode, componentProductCode, sortOrder, required));
    List<BundleComponentDto> components = loadBundleComponentsBatch(List.of(bundleProductCode))
        .getOrDefault(bundleProductCode, List.of());
    publishProductSyncOutbox(bundle);
    return toProductDto(bundle, components);
  }

  @CacheEvict(cacheNames = "catalogProducts", key = "#productCode")
  @Transactional
  public ProductDto publishProduct(String productCode) {
    EpcProduct product = productRepository.findById(productCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "상품을 찾을 수 없습니다: " + productCode));
    product.publish();
    EpcProduct saved = productRepository.saveAndFlush(product);
    publishProductSyncOutbox(saved);
    log.info("EPC 상품 대리점 즉시 배포 완료 - productCode: {}, version: {}",
        saved.getProductCode(), saved.getProductVersion());
    List<BundleComponentDto> components = "BUNDLE".equalsIgnoreCase(saved.getLineType())
        ? loadBundleComponentsBatch(List.of(productCode)).getOrDefault(productCode, List.of())
        : List.of();
    return toProductDto(saved, components);
  }

  @CacheEvict(cacheNames = "catalogProducts", key = "#productCode")
  @Transactional
  public ProductDto retireProduct(String productCode) {
    EpcProduct product = productRepository.findById(productCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "상품을 찾을 수 없습니다: " + productCode));
    product.retire();
    EpcProduct saved = productRepository.saveAndFlush(product);
    publishProductSyncOutbox(saved);
    log.info("EPC 상품 판매 종료(RETIRED) 및 캐시 무효화 이벤트 발행 - productCode: {}", saved.getProductCode());
    List<BundleComponentDto> components = "BUNDLE".equalsIgnoreCase(saved.getLineType())
        ? loadBundleComponentsBatch(List.of(productCode)).getOrDefault(productCode, List.of())
        : List.of();
    return toProductDto(saved, components);
  }

  @CacheEvict(cacheNames = "catalogProducts", key = "#bundleProductCode")
  @Transactional
  public ProductDto removeBundleComponent(String bundleProductCode, String componentProductCode) {
    EpcProduct bundle = productRepository.findById(bundleProductCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "결합 상품을 찾을 수 없습니다."));
    EpcBundleComponentId compId = new EpcBundleComponentId(bundleProductCode, componentProductCode);
    if (!bundleComponentRepository.existsById(compId)) {
      throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "매핑된 구성품이 없습니다: " + componentProductCode);
    }
    bundleComponentRepository.deleteById(compId);
    bundleComponentRepository.flush();
    List<BundleComponentDto> components = loadBundleComponentsBatch(List.of(bundleProductCode))
        .getOrDefault(bundleProductCode, List.of());
    publishProductSyncOutbox(bundle);
    log.info("결합 구성품 해제 완료 - bundle: {}, component: {}", bundleProductCode, componentProductCode);
    return toProductDto(bundle, components);
  }

  @Transactional(readOnly = true)
  public PageResult<OfferingDto> listOfferings(String productCode, int page, int size) {
    Pageable pageable = PageResult.pageRequest(page, size);
    Page<MarketingOffering> items = (productCode == null || productCode.isBlank())
        ? offeringRepository.findAllByOrderByOfferingCodeAsc(pageable)
        : offeringRepository.findApplicable(productCode, LocalDate.now(), pageable);
    return PageResult.map(items, this::toOfferingDto);
  }

  @Transactional(readOnly = true)
  public OfferingDto evaluateOffering(String offeringCode, String productCode) {
    MarketingOffering offering = offeringRepository.findById(offeringCode)
        .filter(o -> o.isApplicableTo(productCode, LocalDate.now()))
        .orElseThrow(() -> new BusinessException(
            ErrorCode.OFFERING_NOT_APPLICABLE, "적용 불가 또는 만료된 프로모션입니다: " + offeringCode));
    return toOfferingDto(offering);
  }

  @Transactional
  public OfferingDto createOffering(CreateOfferingCmd cmd) {
    if (cmd.discountRate() == null
        || cmd.discountRate().compareTo(BigDecimal.ZERO) < 0
        || cmd.discountRate().compareTo(MAX_DISCOUNT) > 0) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "할인율은 0~100% 범위여야 합니다.");
    }
    if (cmd.validTo().isBefore(cmd.validFrom())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "종료일은 시작일보다 빠를 수 없습니다.");
    }
    MarketingOffering saved = offeringRepository.save(new MarketingOffering(
        cmd.offeringCode(), cmd.offeringName(), cmd.targetProductCode(),
        cmd.discountRate(), cmd.validFrom(), cmd.validTo()));
    outboxPublisher.publish("MARKETING_OFFERING", saved.getOfferingCode(), EventTopics.CATALOG_EVENTS,
        new OfferingUpsertedPayload(
            saved.getOfferingCode(), saved.getOfferingName(), saved.getTargetProductCode(),
            saved.getDiscountRate(), saved.getValidFrom(), saved.getValidTo()));
    return toOfferingDto(saved);
  }

  @Transactional(readOnly = true)
  public PageResult<PartnerDto> listPartners(int page, int size) {
    return PageResult.map(
        partnerRepository.findAllByOrderByPartnerCodeAsc(PageResult.pageRequest(page, size)),
        this::toPartnerDto);
  }

  @Cacheable(cacheNames = "catalogPartners", key = "#partnerCode")
  @Transactional(readOnly = true)
  public PartnerDto getPartner(String partnerCode) {
    return partnerRepository.findById(partnerCode)
        .map(this::toPartnerDto)
        .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "존재하지 않는 파트너입니다: " + partnerCode));
  }

  @CacheEvict(cacheNames = "catalogPartners", key = "#cmd.partnerCode()")
  @Transactional
  public PartnerDto createPartner(CreatePartnerCmd cmd) {
    if (!ALLOWED_CHANNELS.contains(cmd.channelType())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "허용되지 않은 유통 채널입니다.");
    }
    if (cmd.commissionRate() == null
        || cmd.commissionRate().compareTo(BigDecimal.ZERO) < 0
        || cmd.commissionRate().compareTo(MAX_COMMISSION) > 0) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "수수료율은 0~50% 범위여야 합니다.");
    }
    PartnerPolicy saved = partnerRepository.save(new PartnerPolicy(
        cmd.partnerCode(), cmd.partnerName(), cmd.channelType(), cmd.commissionRate()));
    outboxPublisher.publish("PARTNER_POLICY", saved.getPartnerCode(), EventTopics.CATALOG_EVENTS,
        new PartnerUpsertedPayload(
            saved.getPartnerCode(), saved.getPartnerName(), saved.getChannelType(), saved.getCommissionRate()));
    return toPartnerDto(saved);
  }

  private void publishProductSyncOutbox(EpcProduct saved) {
    outboxPublisher.publish("EPC_PRODUCT", saved.getProductCode(), EventTopics.CATALOG_EVENTS,
        new ProductUpsertedPayload(
            saved.getProductCode(), saved.getProductName(), saved.getLineType(),
            saved.getMonthlyFee(), saved.isActive()));
    outboxPublisher.publish("EPC_PRODUCT", saved.getProductCode(), EventTopics.CATALOG_EVENTS,
        new ProductPublishedPayload(
            saved.getProductCode(), saved.getProductName(), saved.getLineType(),
            saved.getEntityBrand(), saved.getPricingModel(), saved.getMonthlyFee(),
            saved.getUnitPrice(), saved.getProductVersion(), saved.getLifecycleStatus(), saved.isActive()));
  }

  private Map<String, List<BundleComponentDto>> loadBundleComponentsBatch(List<String> bundleCodes) {
    if (bundleCodes.isEmpty()) {
      return Map.of();
    }
    List<EpcBundleComponent> relations =
        bundleComponentRepository.findByIdBundleProductCodeInOrderBySortOrderAsc(bundleCodes);
    if (relations.isEmpty()) {
      return Map.of();
    }
    Set<String> componentIds = relations.stream()
        .map(r -> r.getId().getComponentProductCode())
        .collect(Collectors.toSet());
    Map<String, EpcProduct> productById = productRepository.findAllById(componentIds).stream()
        .collect(Collectors.toMap(EpcProduct::getProductCode, Function.identity()));

    return relations.stream()
        .collect(Collectors.groupingBy(
            r -> r.getId().getBundleProductCode(),
            Collectors.mapping(r -> {
              EpcProduct comp = productById.get(r.getId().getComponentProductCode());
              return new BundleComponentDto(
                  r.getId().getComponentProductCode(),
                  comp != null ? comp.getProductName() : r.getId().getComponentProductCode(),
                  comp != null ? comp.getLineType() : "WIRED",
                  comp != null ? comp.getCfsSpecCode() : "CFS-STD",
                  comp != null ? comp.getRfsSpecCode() : "RFS-STD",
                  r.getSortOrder(),
                  r.isRequired()
              );
            }, Collectors.toList())
        ));
  }

  private ProductDto toProductDto(EpcProduct p, List<BundleComponentDto> components) {
    return new ProductDto(
        p.getProductCode(), p.getProductName(), p.getLineType(), p.getMonthlyFee(),
        p.getCfsSpecCode(), p.getRfsSpecCode(), p.isActive(),
        p.getEntityBrand(), p.getPricingModel(), p.getUnitPrice(),
        p.getProductVersion(), p.getLifecycleStatus(), p.getSpecAttributesJson(), components);
  }

  private OfferingDto toOfferingDto(MarketingOffering o) {
    return new OfferingDto(
        o.getOfferingCode(), o.getOfferingName(), o.getTargetProductCode(),
        o.getDiscountRate(), o.getValidFrom(), o.getValidTo());
  }

  private PartnerDto toPartnerDto(PartnerPolicy p) {
    return new PartnerDto(p.getPartnerCode(), p.getPartnerName(), p.getChannelType(), p.getCommissionRate());
  }

  private String normalize(String value, String fallback) {
    return (value == null || value.isBlank()) ? fallback : value.trim().toUpperCase();
  }

  public record CreateProductCmd(
      String productCode,
      String productName,
      String lineType,
      BigDecimal monthlyFee,
      String cfsSpecCode,
      String rfsSpecCode,
      String entityBrand,
      String pricingModel,
      BigDecimal unitPrice,
      String lifecycleStatus,
      String specAttributesJson
  ) {
    public CreateProductCmd(
        String productCode, String productName, String lineType,
        BigDecimal monthlyFee, String cfsSpecCode, String rfsSpecCode
    ) {
      this(productCode, productName, lineType, monthlyFee, cfsSpecCode, rfsSpecCode,
          "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", null);
    }
  }

  public record CreateOfferingCmd(
      String offeringCode, String offeringName, String targetProductCode,
      BigDecimal discountRate, LocalDate validFrom, LocalDate validTo
  ) {}

  public record CreatePartnerCmd(
      String partnerCode, String partnerName, String channelType, BigDecimal commissionRate
  ) {}

  public record BundleComponentDto(
      String componentProductCode,
      String componentProductName,
      String lineType,
      String cfsSpecCode,
      String rfsSpecCode,
      int sortOrder,
      boolean required
  ) {}

  public record ProductDto(
      String productCode,
      String productName,
      String lineType,
      BigDecimal monthlyFee,
      String cfsSpecCode,
      String rfsSpecCode,
      boolean active,
      String entityBrand,
      String pricingModel,
      BigDecimal unitPrice,
      int productVersion,
      String lifecycleStatus,
      String specAttributesJson,
      List<BundleComponentDto> components
  ) {}

  public record OfferingDto(
      String offeringCode, String offeringName, String targetProductCode,
      BigDecimal discountRate, LocalDate validFrom, LocalDate validTo
  ) {}

  public record PartnerDto(
      String partnerCode, String partnerName, String channelType, BigDecimal commissionRate
  ) {}
}
