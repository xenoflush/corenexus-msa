package io.corenexus.core.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Sanitized error codes across CoreNexus microservices.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

  INVALID_REQUEST(400, "NEXUS-400", "입력 값이 올바르지 않습니다."),
  UNAUTHORIZED(401, "NEXUS-4010", "인증이 필요하거나 인증 정보가 유효하지 않습니다."),
  INVALID_PARTY_STATUS(400, "NEXUS-401", "유효하지 않거나 정지된 고객 상태입니다."),
  PRODUCT_NOT_AVAILABLE(400, "NEXUS-402", "판매 중지되었거나 채널이 일치하지 않는 상품입니다."),
  OFFERING_NOT_APPLICABLE(400, "NEXUS-403", "적용 대상이 아니거나 유효기간이 만료된 프로모션입니다."),
  FORBIDDEN(403, "NEXUS-4030", "해당 작업에 대한 접근 권한이 없습니다."),
  WIRED_FEASIBILITY_FAILED(400, "NEXUS-404", "유선 설치 주소 또는 선로 가용성 검증을 통과하지 못했습니다."),
  RESOURCE_NOT_FOUND(404, "NEXUS-4040", "요청한 리소스를 찾을 수 없습니다."),
  INVALID_STATE_TRANSITION(409, "NEXUS-409", "허용되지 않은 상태 전이 요청입니다."),
  CONFLICT_DUPLICATE(409, "NEXUS-4090", "중복된 요청이거나 데이터 정합성 충돌이 발생했습니다."),
  DUPLICATE_BILLING_CHARGE(409, "NEXUS-410", "동일 주문 및 유형에 대한 과금이 이미 산정되어 있습니다."),
  DUPLICATE_EVENT(409, "NEXUS-411", "이미 처리 완료된 이벤트입니다."),
  RATE_LIMIT_EXCEEDED(429, "NEXUS-4290", "요청 허용량을 초과했습니다. 잠시 후 다시 시도해 주세요."),
  SERVICE_UNAVAILABLE(503, "NEXUS-503", "연계 서비스 일시 장애로 요청을 처리할 수 없습니다."),
  INTERNAL_ERROR(500, "NEXUS-500", "시스템 처리 중 오류가 발생했습니다.");

  private final int httpStatus;
  private final String code;
  private final String defaultMessage;
}
