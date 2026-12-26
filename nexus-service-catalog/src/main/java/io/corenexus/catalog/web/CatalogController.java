package io.corenexus.catalog.web;

import io.corenexus.catalog.service.CatalogDomainService;
import io.corenexus.catalog.service.CatalogDomainService.CreateOfferingCmd;
import io.corenexus.catalog.service.CatalogDomainService.CreatePartnerCmd;
import io.corenexus.catalog.service.CatalogDomainService.CreateProductCmd;
import io.corenexus.catalog.service.CatalogDomainService.OfferingDto;
import io.corenexus.catalog.service.CatalogDomainService.PartnerDto;
import io.corenexus.catalog.service.CatalogDomainService.ProductDto;
import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.api.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for EPC, Marketing & Offering, Partner policy, and immediate channel publish.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CatalogController {

  private final CatalogDomainService catalogService;

  @GetMapping("/epc/products")
  public ApiResponse<PageResult<ProductDto>> listProducts(
      @RequestParam(required = false) String lineType,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(catalogService.listProducts(lineType, page, size));
  }

  @GetMapping("/epc/products/{productCode}")
  public ApiResponse<ProductDto> getProduct(@PathVariable String productCode) {
    return ApiResponse.ok(catalogService.getProduct(productCode));
  }

  @PostMapping("/epc/products")
  public ApiResponse<ProductDto> createProduct(@Valid @RequestBody ProductPayload payload) {
    return ApiResponse.ok("EPC 상품이 등록되었습니다.", catalogService.createProduct(new CreateProductCmd(
        payload.productCode().trim(),
        payload.productName().trim(),
        payload.lineType(),
        payload.monthlyFee(),
        payload.cfsSpecCode().trim(),
        payload.rfsSpecCode().trim(),
        payload.entityBrand(),
        payload.pricingModel(),
        payload.unitPrice(),
        payload.lifecycleStatus(),
        payload.specAttributesJson())));
  }

  @PostMapping("/epc/products/{productCode}/components")
  public ApiResponse<ProductDto> addBundleComponent(
      @PathVariable String productCode,
      @Valid @RequestBody BundleComponentPayload payload
  ) {
    return ApiResponse.ok("결합 상품 구성품이 추가되었습니다.", catalogService.addBundleComponent(
        productCode, payload.componentProductCode().trim(), payload.sortOrder(), payload.required()));
  }

  @PostMapping("/epc/products/{productCode}/publish")
  public ApiResponse<ProductDto> publishProduct(@PathVariable String productCode) {
    return ApiResponse.ok("상품이 대리점 및 주문 채널에 즉시 배포되었습니다.", catalogService.publishProduct(productCode));
  }

  @PostMapping("/epc/products/{productCode}/retire")
  public ApiResponse<ProductDto> retireProduct(@PathVariable String productCode) {
    return ApiResponse.ok("상품이 판매 종료(RETIRED) 처리되어 주문 채널에서 즉시 제외되었습니다.",
        catalogService.retireProduct(productCode));
  }

  @DeleteMapping("/epc/products/{productCode}/components/{componentProductCode}")
  public ApiResponse<ProductDto> removeBundleComponent(
      @PathVariable String productCode,
      @PathVariable String componentProductCode
  ) {
    return ApiResponse.ok("결합 상품 구성품이 제거되었습니다.",
        catalogService.removeBundleComponent(productCode, componentProductCode));
  }

  @GetMapping("/offerings")
  public ApiResponse<PageResult<OfferingDto>> listOfferings(
      @RequestParam(required = false) String productCode,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(catalogService.listOfferings(productCode, page, size));
  }

  @GetMapping("/offerings/{offeringCode}/evaluate")
  public ApiResponse<OfferingDto> evaluateOffering(
      @PathVariable String offeringCode,
      @RequestParam String productCode
  ) {
    return ApiResponse.ok(catalogService.evaluateOffering(offeringCode, productCode));
  }

  @PostMapping("/offerings")
  public ApiResponse<OfferingDto> createOffering(@Valid @RequestBody OfferingPayload payload) {
    return ApiResponse.ok("프로모션 오퍼링이 등록되었습니다.", catalogService.createOffering(new CreateOfferingCmd(
        payload.offeringCode().trim(), payload.offeringName().trim(), payload.targetProductCode().trim(),
        payload.discountRate(), payload.validFrom(), payload.validTo())));
  }

  @GetMapping("/partners")
  public ApiResponse<PageResult<PartnerDto>> listPartners(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return ApiResponse.ok(catalogService.listPartners(page, size));
  }

  @GetMapping("/partners/{partnerCode}")
  public ApiResponse<PartnerDto> getPartner(@PathVariable String partnerCode) {
    return ApiResponse.ok(catalogService.getPartner(partnerCode));
  }

  @PostMapping("/partners")
  public ApiResponse<PartnerDto> createPartner(@Valid @RequestBody PartnerPayload payload) {
    return ApiResponse.ok("파트너 정책이 등록되었습니다.", catalogService.createPartner(new CreatePartnerCmd(
        payload.partnerCode().trim(), payload.partnerName().trim(), payload.channelType(), payload.commissionRate())));
  }

  public record ProductPayload(
      @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String productCode,
      @NotBlank @Size(max = 120) String productName,
      @NotBlank @Pattern(regexp = "WIRELESS|WIRED|BUNDLE|MEDIA_IPTV|AI_SUBSCRIPTION|SLICE_6G") String lineType,
      @NotNull @DecimalMin("0") BigDecimal monthlyFee,
      @NotBlank @Size(max = 40) String cfsSpecCode,
      @NotBlank @Size(max = 40) String rfsSpecCode,
      @Pattern(regexp = "MOBILE_BRAND|WIRELINE_MEDIA_BRAND|B2B_LINK_BRAND") String entityBrand,
      @Pattern(regexp = "FLAT|SUBSCRIPTION|USAGE_TIER") String pricingModel,
      @DecimalMin("0") BigDecimal unitPrice,
      @Pattern(regexp = "DRAFT|PUBLISHED|RETIRED") String lifecycleStatus,
      @Size(max = 2000) String specAttributesJson
  ) {}

  public record BundleComponentPayload(
      @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String componentProductCode,
      @Min(1) int sortOrder,
      boolean required
  ) {}

  public record OfferingPayload(
      @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String offeringCode,
      @NotBlank @Size(max = 120) String offeringName,
      @NotBlank @Size(max = 40) String targetProductCode,
      @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal discountRate,
      @NotNull LocalDate validFrom,
      @NotNull LocalDate validTo
  ) {}

  public record PartnerPayload(
      @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String partnerCode,
      @NotBlank @Size(max = 100) String partnerName,
      @NotBlank @Pattern(regexp = "AGENCY|ONLINE|AFFILIATE") String channelType,
      @NotNull @DecimalMin("0") @DecimalMax("50") BigDecimal commissionRate
  ) {}
}
