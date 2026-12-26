package io.corenexus.gateway.security;

import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Applies ISMS/OWASP security response headers to every Gateway HTTP response.
 */
@Component
public class GatewaySecurityHeadersFilter implements WebFilter, Ordered {

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE + 10;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    HttpHeaders headers = exchange.getResponse().getHeaders();
    headers.set("X-Content-Type-Options", "nosniff");
    headers.set("X-Frame-Options", "DENY");
    headers.set("Referrer-Policy", "no-referrer");
    headers.set("Permissions-Policy", "geolocation=(), microphone=(), camera=()");
    headers.set("Content-Security-Policy", "default-src 'self'");
    headers.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
    if (exchange.getRequest().getURI().getPath().startsWith("/api/")) {
      headers.setCacheControl("no-store");
    }
    return chain.filter(exchange);
  }
}
