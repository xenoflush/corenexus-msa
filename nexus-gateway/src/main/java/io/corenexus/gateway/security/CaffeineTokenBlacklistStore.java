package io.corenexus.gateway.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * In-memory bounded Caffeine JWT blacklist used in local single-node Gateway mode.
 */
@Component
@ConditionalOnProperty(name = "nexus.gateway.rate-limit.mode", havingValue = "local", matchIfMissing = true)
public class CaffeineTokenBlacklistStore implements TokenBlacklistStore {

  private final Cache<String, Long> revokedTokens = Caffeine.newBuilder()
      .maximumSize(50_000)
      .expireAfter(new Expiry<String, Long>() {
        @Override
        public long expireAfterCreate(String key, Long ttlNanos, long currentTime) {
          return ttlNanos;
        }

        @Override
        public long expireAfterUpdate(String key, Long ttlNanos, long currentTime, long currentDuration) {
          return ttlNanos;
        }

        @Override
        public long expireAfterRead(String key, Long ttlNanos, long currentTime, long currentDuration) {
          return currentDuration;
        }
      })
      .build();

  @Override
  public Mono<Void> revoke(String jti, Duration ttl) {
    if (jti == null || jti.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
      return Mono.empty();
    }
    revokedTokens.put(jti, ttl.toNanos());
    return Mono.empty();
  }

  @Override
  public Mono<Boolean> isRevoked(String jti) {
    if (jti == null || jti.isBlank()) {
      return Mono.just(false);
    }
    return Mono.just(revokedTokens.getIfPresent(jti) != null);
  }
}
