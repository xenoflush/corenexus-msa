package io.corenexus.gateway.security;

import java.time.Duration;
import reactor.core.publisher.Mono;

/**
 * Stores revoked JWT IDs (jti) until natural token expiration for immediate logout enforcement.
 */
public interface TokenBlacklistStore {

  Mono<Void> revoke(String jti, Duration ttl);

  Mono<Boolean> isRevoked(String jti);
}
