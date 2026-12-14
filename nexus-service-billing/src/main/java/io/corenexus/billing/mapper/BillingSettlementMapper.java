package io.corenexus.billing.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis mapper querying Billing's local CQRS Read Models and consolidated Mobile/Wireline/B2B account statements.
 */
@Mapper
public interface BillingSettlementMapper {

  List<BillingDetailRow> selectMonthlyBillingDetails(
      @Param("billingYm") String billingYm,
      @Param("limit") int limit,
      @Param("offset") int offset
  );

  long countMonthlyBillingDetails(@Param("billingYm") String billingYm);

  List<PartnerSettlementRow> selectPartnerSettlementSummary(
      @Param("billingYm") String billingYm,
      @Param("limit") int limit,
      @Param("offset") int offset
  );

  long countPartnerSettlementSummary();

  List<ConsolidatedStatementRow> selectConsolidatedAccountStatements(
      @Param("billingYm") String billingYm,
      @Param("limit") int limit,
      @Param("offset") int offset
  );

  long countConsolidatedAccountStatements();

  record BillingDetailRow(
      Long chargeId,
      Long partyId,
      String partyName,
      String phoneNumber,
      String orderNo,
      String chargeType,
      String orderChannel,
      String productCode,
      String productName,
      String partnerCode,
      String partnerName,
      String billingYm,
      BigDecimal baseAmount,
      BigDecimal discountAmount,
      BigDecimal proratedAmount,
      BigDecimal partnerCommission,
      String chargeStatus,
      LocalDateTime createdAt,
      Long billingAccountId,
      String entityBrand
  ) {}

  record PartnerSettlementRow(
      String partnerCode,
      String partnerName,
      String channelType,
      BigDecimal commissionRate,
      Long orderCount,
      BigDecimal totalProratedRevenue,
      BigDecimal totalCommissionAmount
  ) {}

  record ConsolidatedStatementRow(
      Long accountId,
      Long partyId,
      String partyName,
      String accountName,
      String accountType,
      BigDecimal subscriptionTotal,
      BigDecimal usageTotal,
      BigDecimal grandTotal,
      Long itemCount
  ) {}
}
