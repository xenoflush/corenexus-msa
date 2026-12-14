package io.corenexus.core.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * Standard API response wrapper shared across Gateway and all CoreNexus microservices.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
    boolean success,
    String code,
    String message,
    T data,
    Instant timestamp
) {

  public static <T> ApiResponse<T> ok(T data) {
    return new ApiResponse<>(true, "OK", "요청이 정상 처리되었습니다.", data, Instant.now());
  }

  public static <T> ApiResponse<T> ok(String message, T data) {
    return new ApiResponse<>(true, "OK", message, data, Instant.now());
  }

  public static ApiResponse<Void> error(String code, String message) {
    return new ApiResponse<>(false, code, message, null, Instant.now());
  }
}
