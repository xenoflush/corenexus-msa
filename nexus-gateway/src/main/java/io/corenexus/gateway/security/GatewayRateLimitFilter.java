package io.corenexus.gateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.corenexus.core.api.ApiResponse;
import io.corenexus.core.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Protects Gateway routes and authentication endpoints from flooding and brute-force abuse.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GatewayRateLimitFilter implements WebFilter, Ordered {

  private final GatewayRateLimiterBackend limiterBackend;
  private final ObjectMapper objectMapper;

  @Value("${nexus.gateway.rate-limit.api-capacity:120}")
  private int apiCapacity;

  @Value("${nexus.gateway.rate-limit.api-refill-per-sec:60}")
  private int apiRefillPerSec;

  @Value("${nexus.gateway.rate-limit.login-capacity:10}")
  private int loginCapacity;

  @Value("${nexus.gateway.rate-limit.login-refill-per-min:10}")
  private int loginRefillPerMin;

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE + 20;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    String path = exchange.getRequest().getURI().getPath();
    if (HttpMethod.OPTIONS.matches(exchange.getRequest().getMethod().name())
        || path.startsWith("/actuator/health")) {
      return chain.filter(exchange);
    }

    String clientIp = exchange.getRequest().getRemoteAddress() != null
        ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()
        : "unknown";
    boolean isLogin = "/api/v1/auth/login".equals(path);
    String bucketKey = (isLogin ? "login:" : "api:") + clientIp;
    int cap = isLogin ? loginCapacity : apiCapacity;
    int refill = isLogin ? loginRefillPerMin : apiRefillPerSec;
    int period = isLogin ? 60 : 1;

    return limiterBackend.tryConsume(bucketKey, cap, refill, period)
        .flatMap(decision -> {
          exchange.getResponse().getHeaders().set("X-RateLimit-Remaining", String.valueOf(decision.remainingTokens()));
          if (decision.allowed()) {
            return chain.filter(exchange);
          }
          log.warn("Gateway Rate Limit 초과 차단 - key: {}, path: {}", bucketKey, path);
          exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
          exchange.getResponse().getHeaders().set("Retry-After", String.valueOf(decision.retryAfterSeconds()));
          exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
          try {
            byte[] bytes = objectMapper.writeValueAsBytes(ApiResponse.error(
                ErrorCode.RATE_LIMIT_EXCEEDED.getCode(),
                ErrorCode.RATE_LIMIT_EXCEEDED.getDefaultMessage()));
            DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
            return exchange.getResponse().writeWith(Mono.just(buffer));
          } catch (Exception ex) {
            return exchange.getResponse().setComplete();
          }
        });
  }
}
