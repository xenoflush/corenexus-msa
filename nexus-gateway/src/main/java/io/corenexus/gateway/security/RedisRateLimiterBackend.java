package io.corenexus.gateway.security;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Atomic Redis Lua token-bucket rate limiter for multi-instance Docker/production Gateway clusters.
 */
@Component
@ConditionalOnProperty(name = "nexus.gateway.rate-limit.mode", havingValue = "redis")
public class RedisRateLimiterBackend implements GatewayRateLimiterBackend {

  private static final RedisScript<List> TOKEN_BUCKET_SCRIPT = RedisScript.of("""
      local key = KEYS[1]
      local capacity = tonumber(ARGV[1])
      local refill = tonumber(ARGV[2])
      local period = tonumber(ARGV[3])
      local now = tonumber(ARGV[4])
      local data = redis.call('HMGET', key, 'tokens', 'ts')
      local tokens = tonumber(data[1])
      local ts = tonumber(data[2])
      if tokens == nil then
        tokens = capacity
        ts = now
      else
        local elapsed = math.max(0, now - ts)
        tokens = math.min(capacity, tokens + (elapsed * refill / period))
        ts = now
      end
      local allowed = 0
      if tokens >= 1 then
        tokens = tokens - 1
        allowed = 1
      end
      redis.call('HMSET', key, 'tokens', tokens, 'ts', ts)
      redis.call('EXPIRE', key, math.max(60, period * 2))
      return {allowed, math.floor(tokens)}
      """, List.class);

  private final ReactiveStringRedisTemplate redisTemplate;

  public RedisRateLimiterBackend(ReactiveStringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  @Override
  public Mono<RateLimitDecision> tryConsume(
      String key,
      int capacity,
      int refillTokensPerPeriod,
      int periodSeconds
  ) {
    long nowSec = System.currentTimeMillis() / 1000L;
    return redisTemplate.execute(
            TOKEN_BUCKET_SCRIPT,
            List.of("nexus:rl:" + key),
            List.of(
                String.valueOf(capacity),
                String.valueOf(refillTokensPerPeriod),
                String.valueOf(Math.max(1, periodSeconds)),
                String.valueOf(nowSec)))
        .timeout(Duration.ofSeconds(1))
        .next()
        .map(res -> {
          long allowed = ((Number) res.get(0)).longValue();
          long remaining = ((Number) res.get(1)).longValue();
          return new RateLimitDecision(allowed == 1L, remaining, allowed == 1L ? 0L : 1L);
        })
        .onErrorReturn(new RateLimitDecision(true, 1L, 0L));
  }
}
