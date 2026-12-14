package io.corenexus.core.web;

import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.BusinessException;
import io.corenexus.core.exception.ErrorCode;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Shared global exception handler returning sanitized errors across all servlet microservices.
 */
@Slf4j
@RestControllerAdvice
public class NexusMsaExceptionHandler {

  @ExceptionHandler(BusinessException.class)
  public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException ex) {
    ErrorCode errorCode = ex.getErrorCode();
    log.warn("비즈니스 예외 - code: {}, message: {}", errorCode.getCode(), ex.getMessage());
    return ResponseEntity
        .status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.getCode(), ex.getMessage()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ApiResponse<Void>> handleValidationException(MethodArgumentNotValidException ex) {
    String detail = ex.getBindingResult().getFieldErrors().stream()
        .map(err -> err.getField() + ": " + err.getDefaultMessage())
        .collect(Collectors.joining(", "));
    log.warn("요청 검증 실패 - detail: {}", detail);
    return ResponseEntity
        .status(ErrorCode.INVALID_REQUEST.getHttpStatus())
        .body(ApiResponse.error(ErrorCode.INVALID_REQUEST.getCode(), detail));
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(HttpMessageNotReadableException ex) {
    log.warn("요청 본문 역직렬화 실패 - reason: {}", ex.getMessage());
    return ResponseEntity
        .status(ErrorCode.INVALID_REQUEST.getHttpStatus())
        .body(ApiResponse.error(ErrorCode.INVALID_REQUEST.getCode(), "요청 JSON 형식 또는 값 타입이 올바르지 않습니다."));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  public ResponseEntity<ApiResponse<Void>> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
    log.warn("데이터 무결성 제약 위반 감지 - message: {}", ex.getMostSpecificCause().getMessage());
    return ResponseEntity
        .status(ErrorCode.CONFLICT_DUPLICATE.getHttpStatus())
        .body(ApiResponse.error(ErrorCode.CONFLICT_DUPLICATE.getCode(), ErrorCode.CONFLICT_DUPLICATE.getDefaultMessage()));
  }

  @ExceptionHandler(AuthenticationException.class)
  public ResponseEntity<ApiResponse<Void>> handleAuthenticationException(AuthenticationException ex) {
    log.warn("인증 실패 - reason: {}", ex.getMessage());
    return ResponseEntity
        .status(ErrorCode.UNAUTHORIZED.getHttpStatus())
        .body(ApiResponse.error(ErrorCode.UNAUTHORIZED.getCode(), ErrorCode.UNAUTHORIZED.getDefaultMessage()));
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ApiResponse<Void>> handleAccessDeniedException(AccessDeniedException ex) {
    log.warn("권한 거부 - reason: {}", ex.getMessage());
    return ResponseEntity
        .status(ErrorCode.FORBIDDEN.getHttpStatus())
        .body(ApiResponse.error(ErrorCode.FORBIDDEN.getCode(), ErrorCode.FORBIDDEN.getDefaultMessage()));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
    log.error("처리되지 않은 시스템 예외", ex);
    return ResponseEntity
        .status(ErrorCode.INTERNAL_ERROR.getHttpStatus())
        .body(ApiResponse.error(ErrorCode.INTERNAL_ERROR.getCode(), ErrorCode.INTERNAL_ERROR.getDefaultMessage()));
  }
}
