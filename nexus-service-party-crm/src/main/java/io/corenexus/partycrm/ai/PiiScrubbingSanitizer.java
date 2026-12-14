package io.corenexus.partycrm.ai;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.partycrm.ai.AiAdvisorPort.AnonymizedCustomerContext;
import io.corenexus.partycrm.ai.AiAdvisorPort.AnonymizedTicketContext;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Enforces Zero-PII boundary before sending customer or ticket signals to Public Cloud AI advisors.
 */
@Component
public class PiiScrubbingSanitizer {

  private static final Pattern MOBILE_PHONE = Pattern.compile("01[016789][-\\s]?\\d{3,4}[-\\s]?\\d{4}");
  private static final Pattern WIRE_PHONE = Pattern.compile("0[2-6]\\d?[-\\s]?\\d{3,4}[-\\s]?\\d{4}");
  private static final Pattern RRN_PATTERN = Pattern.compile("\\d{6}[-\\s]?[1-4]\\d{6}");

  public AnonymizedCustomerContext sanitizeCustomerContext(
      String pseudonymKey,
      String customerSegment,
      int monthlyDataGb,
      java.util.List<String> activeProductCodes,
      java.util.List<String> activeChannels,
      String rawPartyNameForLeakCheck
  ) {
    assertValidPseudonym(pseudonymKey);
    assertNoPiiLeak(customerSegment, rawPartyNameForLeakCheck);
    for (String code : activeProductCodes) {
      assertNoPiiLeak(code, rawPartyNameForLeakCheck);
    }
    for (String ch : activeChannels) {
      assertNoPiiLeak(ch, rawPartyNameForLeakCheck);
    }
    return new AnonymizedCustomerContext(
        pseudonymKey, customerSegment, Math.max(0, monthlyDataGb), activeProductCodes, activeChannels);
  }

  public AnonymizedTicketContext sanitizeTicketContext(
      String pseudonymKey,
      String category,
      String rawSummary,
      String relatedOrderStatus,
      String rawPartyName
  ) {
    assertValidPseudonym(pseudonymKey);
    String scrubbed = rawSummary == null ? "" : rawSummary;
    scrubbed = MOBILE_PHONE.matcher(scrubbed).replaceAll("[REDACTED_PHONE]");
    scrubbed = WIRE_PHONE.matcher(scrubbed).replaceAll("[REDACTED_PHONE]");
    scrubbed = RRN_PATTERN.matcher(scrubbed).replaceAll("[REDACTED_ID]");
    if (rawPartyName != null && rawPartyName.trim().length() >= 2) {
      scrubbed = scrubbed.replace(rawPartyName.trim(), "[REDACTED_NAME]");
    }
    return new AnonymizedTicketContext(pseudonymKey, category, scrubbed, relatedOrderStatus);
  }

  private void assertValidPseudonym(String pseudonymKey) {
    if (pseudonymKey == null || !pseudonymKey.startsWith("ANON-")) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "AI 연계는 비식별 토큰(ANON-*)으로만 허용됩니다.");
    }
  }

  public void assertNoPiiLeak(String text, String rawPartyName) {
    if (text == null || text.isBlank()) {
      return;
    }
    if (MOBILE_PHONE.matcher(text).find() || WIRE_PHONE.matcher(text).find() || RRN_PATTERN.matcher(text).find()) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "클라우드 AI 컨텍스트 내 개인정보 패턴이 감지되어 전송을 차단했습니다.");
    }
    if (rawPartyName != null && rawPartyName.trim().length() >= 2 && text.contains(rawPartyName.trim())) {
      throw new BusinessException(ErrorCode.INVALID_REQUEST, "클라우드 AI 컨텍스트 내 고객 실명 포함이 감지되어 차단했습니다.");
    }
  }
}
