package io.corenexus.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.ErrorCode;
import io.corenexus.core.security.InternalEventHmacSigner;
import io.corenexus.core.security.NexusJwtTokenProvider;
import io.corenexus.core.security.NexusJwtTokenProvider.TokenDetails;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Enforces Zero-Trust JWT validation, RBAC edge guards, and internal header spoofing removal at Gateway.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatewayJwtAuthFilter implements WebFilter, Ordered {

  private static final String BEARER_PREFIX = "Bearer ";

  private final NexusJwtTokenProvider tokenProvider;
  private final TokenBlacklistStore tokenBlacklistStore;
  private final ObjectMapper objectMapper;

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE + 30;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    ServerHttpRequest sanitizedRequest = exchange.getRequest().mutate()
        .headers(headers -> {
          headers.remove(InternalEventHmacSigner.HEADER_SIGNATURE);
          headers.remove(InternalEventHmacSigner.HEADER_TIMESTAMP);
          headers.remove(InternalEventHmacSigner.HEADER_EVENT_ID);
          headers.remove(InternalEventHmacSigner.HEADER_TOPIC);
          headers.remove("X-Internal-Service");
        })
        .build();
    ServerWebExchange sanitizedExchange = exchange.mutate().request(sanitizedRequest).build();

    String path = sanitizedRequest.getURI().getPath();
    String method = sanitizedRequest.getMethod().name();

    if (HttpMethod.OPTIONS.matches(method) || isPublicEndpoint(path, method)) {
      return chain.filter(sanitizedExchange);
    }

    if (path.startsWith("/internal")) {
      return writeError(sanitizedExchange, HttpStatus.FORBIDDEN,
          ErrorCode.FORBIDDEN.getCode(), "내부 이벤트 경로는 외부 게이트웨이에서 접근할 수 없습니다.");
    }

    String authHeader = sanitizedRequest.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
      return writeError(sanitizedExchange, HttpStatus.UNAUTHORIZED,
          ErrorCode.UNAUTHORIZED.getCode(), ErrorCode.UNAUTHORIZED.getDefaultMessage());
    }

    String token = authHeader.substring(BEARER_PREFIX.length()).trim();
    TokenDetails details;
    try {
      details = tokenProvider.parseDetailed(token);
    } catch (Exception ex) {
      log.warn("Gateway JWT 검증 실패 - path: {}, reason: {}", path, ex.getMessage());
      return writeError(sanitizedExchange, HttpStatus.UNAUTHORIZED,
          ErrorCode.UNAUTHORIZED.getCode(), "유효하지 않거나 만료된 인증 토큰입니다.");
    }

    return tokenBlacklistStore.isRevoked(details.jti())
        .flatMap(revoked -> {
          if (Boolean.TRUE.equals(revoked)) {
            log.warn("Gateway 폐기된 JWT 차단 - user: {}, path: {}", details.username(), path);
            return writeError(sanitizedExchange, HttpStatus.UNAUTHORIZED,
                ErrorCode.UNAUTHORIZED.getCode(), "로그아웃되어 폐기된 인증 토큰입니다.");
          }
          if (requiresAdminRole(path, method) && !details.roles().contains("ROLE_ADMIN")) {
            log.warn("Gateway ADMIN 권한 거부 - user: {}, path: {}", details.username(), path);
            return writeError(sanitizedExchange, HttpStatus.FORBIDDEN,
                ErrorCode.FORBIDDEN.getCode(), ErrorCode.FORBIDDEN.getDefaultMessage());
          }
          return chain.filter(sanitizedExchange);
        });
  }

  private boolean isPublicEndpoint(String path, String method) {
    return "/actuator/health".equals(path)
        || path.startsWith("/actuator/health/")
        || "/actuator/info".equals(path)
        || ("/api/v1/auth/login".equals(path) && HttpMethod.POST.matches(method))
        || ("/api/v1/msa/topology".equals(path) && HttpMethod.GET.matches(method));
  }

  private boolean requiresAdminRole(String path, String method) {
    if (path.startsWith("/actuator")) {
      return true;
    }
    return HttpMethod.POST.matches(method) && path.startsWith("/api/v1/msa/") && path.contains("/messaging/");
  }

  private Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, String code, String message) {
    exchange.getResponse().setStatusCode(status);
    exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
    try {
      byte[] bytes = objectMapper.writeValueAsBytes(ApiResponse.error(code, message));
      DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
      return exchange.getResponse().writeWith(Mono.just(buffer));
    } catch (Exception ex) {
      return exchange.getResponse().setComplete();
    }
  }
}
