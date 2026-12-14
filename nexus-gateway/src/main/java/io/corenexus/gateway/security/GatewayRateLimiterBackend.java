package io.corenexus.gateway.security;

import reactor.core.publisher.Mono;

/**
 * Reactive token-bucket rate limiter backend abstraction (Caffeine local vs Redis distributed).
 */
public interface GatewayRateLimiterBackend {

  Mono<RateLimitDecision> tryConsume(String key, int capacity, int refillTokensPerPeriod, int periodSeconds);

  record RateLimitDecision(boolean allowed, long remainingTokens, long retryAfterSeconds) {}
}
