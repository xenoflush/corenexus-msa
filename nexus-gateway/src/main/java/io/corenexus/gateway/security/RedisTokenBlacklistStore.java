package io.corenexus.gateway.security;

import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Distributed Redis-backed JWT blacklist for multi-instance Docker/production Gateway clusters.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "nexus.gateway.rate-limit.mode", havingValue = "redis")
public class RedisTokenBlacklistStore implements TokenBlacklistStore {

  private static final String KEY_PREFIX = "nexus:jwt:revoked:";

  private final ReactiveStringRedisTemplate redisTemplate;

  public RedisTokenBlacklistStore(ReactiveStringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  @Override
  public Mono<Void> revoke(String jti, Duration ttl) {
    if (jti == null || jti.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
      return Mono.empty();
    }
    return redisTemplate.opsForValue()
        .set(KEY_PREFIX + jti, "1", ttl)
        .timeout(Duration.ofSeconds(1))
        .onErrorResume(ex -> {
          log.warn("Redis JWT 폐기 기록 실패 - jti: {}, reason: {}", jti, ex.getMessage());
          return Mono.just(false);
        })
        .then();
  }

  @Override
  public Mono<Boolean> isRevoked(String jti) {
    if (jti == null || jti.isBlank()) {
      return Mono.just(false);
    }
    return redisTemplate.hasKey(KEY_PREFIX + jti)
        .timeout(Duration.ofSeconds(1))
        .onErrorResume(ex -> {
          log.warn("Redis JWT 폐기 조회 실패 - reason: {}", ex.getMessage());
          return Mono.just(false);
        });
  }
}
