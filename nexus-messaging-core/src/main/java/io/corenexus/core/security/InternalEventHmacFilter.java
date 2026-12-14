package io.corenexus.core.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Verifies HMAC-SHA256 signatures and replay timestamps on /internal/events requests before MVC binding.
 */
@Slf4j
public class InternalEventHmacFilter extends OncePerRequestFilter {

  private final InternalEventHmacSigner hmacSigner;
  private final ObjectMapper objectMapper;

  public InternalEventHmacFilter(InternalEventHmacSigner hmacSigner, ObjectMapper objectMapper) {
    this.hmacSigner = hmacSigner;
    this.objectMapper = objectMapper;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !(HttpMethod.POST.matches(request.getMethod())
        && "/internal/events".equals(request.getRequestURI()));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain filterChain
  ) throws ServletException, IOException {
    CachedBodyHttpServletRequest wrapped;
    try {
      wrapped = new CachedBodyHttpServletRequest(request);
    } catch (IllegalArgumentException ex) {
      writeUnauthorized(response, "내부 이벤트 페이로드 크기가 허용 범위를 초과했습니다.");
      return;
    }

    String timestamp = wrapped.getHeader(InternalEventHmacSigner.HEADER_TIMESTAMP);
    String eventId = wrapped.getHeader(InternalEventHmacSigner.HEADER_EVENT_ID);
    String topic = wrapped.getHeader(InternalEventHmacSigner.HEADER_TOPIC);
    String signature = wrapped.getHeader(InternalEventHmacSigner.HEADER_SIGNATURE);

    if (!hmacSigner.verify(timestamp, eventId, topic, signature, wrapped.getCachedBody())) {
      log.warn("내부 이벤트 HMAC 검증 실패 - eventId: {}, topic: {}, remoteAddr: {}",
          eventId, topic, request.getRemoteAddr());
      writeUnauthorized(response, "내부 이벤트 HMAC 서명 또는 타임스탬프 검증에 실패했습니다.");
      return;
    }

    UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
        "internal-event-bus",
        null,
        List.of(new SimpleGrantedAuthority("ROLE_INTERNAL_EVENT"))
    );
    SecurityContextHolder.getContext().setAuthentication(auth);
    filterChain.doFilter(wrapped, response);
  }

  private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.getWriter().write(
        objectMapper.writeValueAsString(ApiResponse.error(ErrorCode.UNAUTHORIZED.getCode(), message)));
  }
}
