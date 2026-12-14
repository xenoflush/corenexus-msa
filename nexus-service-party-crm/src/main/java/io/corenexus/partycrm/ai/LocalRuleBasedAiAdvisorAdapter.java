package io.corenexus.partycrm.ai;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Deterministic scoring AI advisor running locally when cloud LLM endpoint is inactive.
 */
@Component
@Profile("!cloud-ai")
public class LocalRuleBasedAiAdvisorAdapter implements AiAdvisorPort {

  @Override
  public String providerName() {
    return "LOCAL_HYBRID_SIMULATOR";
  }

  @Override
  public List<PlanRecommendation> recommendPlans(AnonymizedCustomerContext context) {
    List<PlanRecommendation> recs = new ArrayList<>();
    boolean hasWiredOrBundle = context.activeChannels().stream()
        .anyMatch(c -> "WIRED".equalsIgnoreCase(c) || "BUNDLE".equalsIgnoreCase(c));

    if ("B2B_ENTERPRISE".equalsIgnoreCase(context.customerSegment())) {
      recs.add(new PlanRecommendation(
          "6G-SLICE-B2B", "B2B 링크사업 6G B2B 전용 슬라이싱", "OFF-ALL-10",
          new BigDecimal("29000"), 0.94, "기업(B2B_ENTERPRISE) 전용 초저지연 슬라이싱 SLA 적합"));
    }
    if (context.monthlyDataGb() >= 30 || !context.activeProductCodes().contains("AI-PRO-SUB")) {
      recs.add(new PlanRecommendation(
          "AI-PRO-SUB", "AI 에이전트 구독", "OFF-ALL-10",
          new BigDecimal("1490"), 0.91, "월 데이터 사용량(" + context.monthlyDataGb() + "GB) 기반 AI 구독 시너지"));
    }
    if (!hasWiredOrBundle) {
      recs.add(new PlanRecommendation(
          "IPTV-GIGA-BUNDLE", "Giga 1G + IPTV 결합 패키지", "OFF-ALL-10",
          new BigDecimal("11600"), 0.88, "무선 단독 회선 고객 대상 유무선+미디어 결합 교차할인"));
    }
    if (recs.size() < 3) {
      recs.add(new PlanRecommendation(
          "5GX-PRIM-01", "5GX 프라임 플러스", "OFF-5GX-25",
          new BigDecimal("22250"), 0.85, "선택약정 25% 할인 적용 시 실질 요금 절감"));
    }
    return recs;
  }

  @Override
  public TicketAssistResult assistTicket(AnonymizedTicketContext context) {
    if ("RETENTION".equalsIgnoreCase(context.category()) || "COMPLAINT".equalsIgnoreCase(context.category())) {
      return new TicketAssistResult(
          "해지/불만 징후 감지(" + context.category() + "): " + context.scrubbedSummary(),
          "OFF-ALL-10",
          "유무선 결합 전환 또는 선택약정 10~25% 재약정 방어 오퍼 제시 권장"
      );
    }
    return new TicketAssistResult(
        "일반 문의 요약: " + context.scrubbedSummary(),
        "AI-PRO-SUB",
        "AI 구독 체험 및 결합 안내"
    );
  }
}
