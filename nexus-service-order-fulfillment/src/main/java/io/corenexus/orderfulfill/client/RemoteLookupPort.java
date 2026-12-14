package io.corenexus.orderfulfill.client;

import java.math.BigDecimal;
import java.util.List;

/**
 * Remote port decoupling Order-Fulfillment from synchronous Catalog and Party-CRM HTTP clients.
 */
public interface RemoteLookupPort {

  RemoteParty fetchParty(Long partyId);

  RemoteProduct fetchProduct(String productCode);

  void verifyOffering(String offeringCode, String productCode);

  void verifyPartner(String partnerCode);

  default void invalidateProductCache(String productCode) {}

  record RemoteParty(Long partyId, String partyName, String status, boolean active) {}

  record RemoteProductComponent(
      String componentProductCode,
      String componentProductName,
      String lineType,
      String cfsSpecCode,
      String rfsSpecCode,
      int sortOrder,
      boolean required
  ) {}

  record RemoteProduct(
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
      String lifecycleStatus,
      List<RemoteProductComponent> components
  ) {
    public RemoteProduct(
        String productCode,
        String productName,
        String lineType,
        BigDecimal monthlyFee,
        String cfsSpecCode,
        String rfsSpecCode,
        boolean active
    ) {
      this(productCode, productName, lineType, monthlyFee, cfsSpecCode, rfsSpecCode, active,
          "MOBILE_BRAND", "FLAT", BigDecimal.ZERO, "PUBLISHED", List.of());
    }

    public boolean isOrderable() {
      return active && (lifecycleStatus == null || lifecycleStatus.isBlank()
          || "PUBLISHED".equalsIgnoreCase(lifecycleStatus));
    }

    public boolean supportsChannel(String orderChannel) {
      if ("BUNDLE".equalsIgnoreCase(lineType) || "BUNDLE".equalsIgnoreCase(orderChannel)) {
        return "BUNDLE".equalsIgnoreCase(lineType);
      }
      return lineType != null && lineType.equalsIgnoreCase(orderChannel);
    }
  }
}
