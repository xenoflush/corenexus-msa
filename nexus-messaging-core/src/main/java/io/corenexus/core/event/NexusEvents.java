package io.corenexus.core.event;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Versioned domain event payload contracts shared across bounded contexts.
 */
public final class NexusEvents {

  private NexusEvents() {}

  public record PartyUpsertedPayload(
      Long partyId,
      String partyName,
      String maskedPhone,
      String status
  ) {}

  public record PartyAccountUpsertedPayload(
      Long accountId,
      Long partyId,
      String accountName,
      String accountType,
      String consolidatedYn
  ) {}

  public record ProductUpsertedPayload(
      String productCode,
      String productName,
      String lineType,
      BigDecimal monthlyFee,
      boolean active
  ) {}

  public record ProductPublishedPayload(
      String productCode,
      String productName,
      String lineType,
      String entityBrand,
      String pricingModel,
      BigDecimal monthlyFee,
      BigDecimal unitPrice,
      int productVersion,
      String lifecycleStatus,
      boolean active
  ) {}

  public record OfferingUpsertedPayload(
      String offeringCode,
      String offeringName,
      String targetProductCode,
      BigDecimal discountRate,
      LocalDate validFrom,
      LocalDate validTo
  ) {}

  public record PartnerUpsertedPayload(
      String partnerCode,
      String partnerName,
      String channelType,
      BigDecimal commissionRate
  ) {}

  public record OrderSnapshotPayload(
      String orderNo,
      Long partyId,
      String productCode,
      String offeringCode,
      String partnerCode,
      String orderChannel,
      String orderStatus,
      Long billingAccountId
  ) {
    public OrderSnapshotPayload(
        String orderNo,
        Long partyId,
        String productCode,
        String offeringCode,
        String partnerCode,
        String orderChannel,
        String orderStatus
    ) {
      this(orderNo, partyId, productCode, offeringCode, partnerCode, orderChannel, orderStatus, null);
    }
  }

  public record ServiceActivatedPayload(
      String productOrderNo,
      String serviceOrderNo,
      Long partyId,
      String productCode,
      String offeringCode,
      String partnerCode,
      LocalDate activatedDate,
      Long billingAccountId
  ) {
    public ServiceActivatedPayload(
        String productOrderNo,
        String serviceOrderNo,
        Long partyId,
        String productCode,
        String offeringCode,
        String partnerCode,
        LocalDate activatedDate
    ) {
      this(productOrderNo, serviceOrderNo, partyId, productCode, offeringCode, partnerCode, activatedDate, null);
    }
  }

  public record OrderCancelledPayload(
      String productOrderNo,
      String serviceOrderNo,
      Long partyId,
      String reason,
      LocalDate cancelledDate
  ) {}

  public record OrderConvertedPayload(
      String newOrderNo,
      String sourceOrderNo,
      Long partyId,
      Long billingAccountId,
      String conversionType,
      String newProductCode,
      LocalDate convertedDate
  ) {}

  public record UsageMeteredPayload(
      String usageId,
      String orderNo,
      Long partyId,
      Long billingAccountId,
      String metricType,
      BigDecimal quantity,
      String billingYm
  ) {}
}
