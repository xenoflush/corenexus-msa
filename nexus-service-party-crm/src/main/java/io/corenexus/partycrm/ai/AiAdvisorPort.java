package io.corenexus.partycrm.ai;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cloud/Local AI recommendation and retention assist port consuming strictly anonymized context.
 */
public interface AiAdvisorPort {

  String providerName();

  List<PlanRecommendation> recommendPlans(AnonymizedCustomerContext context);

  TicketAssistResult assistTicket(AnonymizedTicketContext context);

  record AnonymizedCustomerContext(
      String pseudonymKey,
      String customerSegment,
      int monthlyDataGb,
      List<String> activeProductCodes,
      List<String> activeChannels
  ) {}

  record AnonymizedTicketContext(
      String pseudonymKey,
      String category,
      String scrubbedSummary,
      String relatedOrderStatus
  ) {}

  record PlanRecommendation(
      String productCode,
      String productName,
      String offeringCode,
      BigDecimal estimatedMonthlySavings,
      double confidenceScore,
      String rationale
  ) {}

  record TicketAssistResult(
      String executiveSummary,
      String suggestedOfferingCode,
      String retentionAction
  ) {}
}
