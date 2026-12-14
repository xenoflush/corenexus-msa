package io.corenexus.orderfulfill.domain;

import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * State machine for ProductOrder supporting forward fulfilment, day-of cancellation, and one-stop conversion.
 */
public enum ProductOrderStatus {
  ACCEPTED,
  VALIDATED,
  IN_PROGRESS,
  COMPLETED,
  FAILED,
  CANCELLED,
  CONVERTED;

  private static final Map<ProductOrderStatus, Set<ProductOrderStatus>> ALLOWED =
      new EnumMap<>(ProductOrderStatus.class);

  static {
    ALLOWED.put(ACCEPTED, EnumSet.of(VALIDATED, FAILED));
    ALLOWED.put(VALIDATED, EnumSet.of(IN_PROGRESS, FAILED));
    ALLOWED.put(IN_PROGRESS, EnumSet.of(COMPLETED, FAILED));
    ALLOWED.put(COMPLETED, EnumSet.of(CANCELLED, CONVERTED));
    ALLOWED.put(FAILED, EnumSet.noneOf(ProductOrderStatus.class));
    ALLOWED.put(CANCELLED, EnumSet.noneOf(ProductOrderStatus.class));
    ALLOWED.put(CONVERTED, EnumSet.noneOf(ProductOrderStatus.class));
  }

  public void validateTransition(ProductOrderStatus target) {
    if (!ALLOWED.getOrDefault(this, EnumSet.noneOf(ProductOrderStatus.class)).contains(target)) {
      throw new BusinessException(
          ErrorCode.INVALID_STATE_TRANSITION,
          "주문 상태 전이가 불가합니다: " + name() + " -> " + target.name());
    }
  }
}
