package io.corenexus.gateway.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Bounded Caffeine-backed token-bucket rate limiter for zero-Redis local execution.
 */
@Component
@ConditionalOnProperty(name = "nexus.gateway.rate-limit.mode", havingValue = "local", matchIfMissing = true)
public class CaffeineRateLimiterBackend implements GatewayRateLimiterBackend {

  private final Cache<String, TokenBucket> buckets = Caffeine.newBuilder()
      .maximumSize(10_000)
      .expireAfterAccess(Duration.ofMinutes(10))
      .build();

  @Override
  public Mono<RateLimitDecision> tryConsume(
      String key,
      int capacity,
      int refillTokensPerPeriod,
      int periodSeconds
  ) {
    TokenBucket bucket = buckets.get(key, ignored -> new TokenBucket(capacity, System.nanoTime()));
    return Mono.just(bucket.consume(capacity, refillTokensPerPeriod, periodSeconds));
  }

  private static final class TokenBucket {
    private double tokens;
    private long lastRefillNanos;

    private TokenBucket(int initialCapacity, long nowNanos) {
      this.tokens = initialCapacity;
      this.lastRefillNanos = nowNanos;
    }

    private synchronized RateLimitDecision consume(int capacity, int refillTokens, int periodSeconds) {
      long now = System.nanoTime();
      double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0;
      if (elapsedSeconds > 0) {
        double refillRatePerSec = (double) refillTokens / Math.max(1, periodSeconds);
        tokens = Math.min(capacity, tokens + elapsedSeconds * refillRatePerSec);
        lastRefillNanos = now;
      }
      if (tokens >= 1.0) {
        tokens -= 1.0;
        return new RateLimitDecision(true, (long) Math.floor(tokens), 0L);
      }
      long retryAfter = Math.max(1L, periodSeconds / Math.max(1, refillTokens));
      return new RateLimitDecision(false, 0L, retryAfter);
    }
  }
}
