package io.corenexus.orderfulfill.service;

import io.corenexus.orderfulfill.repository.NetworkResourcePoolRepository;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Lock-free PostgreSQL FOR UPDATE SKIP LOCKED strategy for high-concurrency resource allocation.
 */
@Component
@Profile("docker")
@RequiredArgsConstructor
public class PostgresSkipLockedResourceClaimStrategy implements ResourceClaimStrategy {

  private final NetworkResourcePoolRepository resourcePoolRepository;

  @Override
  public Optional<String> claimFirstAvailable(String resourceType, String targetStatus, String orderNo) {
    Optional<String> lockedId = resourcePoolRepository.lockFirstAvailableSkipLocked(resourceType);
    if (lockedId.isEmpty()) {
      return Optional.empty();
    }
    String resourceId = lockedId.get();
    if (resourcePoolRepository.claimIfAvailable(resourceId, targetStatus, orderNo) > 0) {
      return Optional.of(resourceId);
    }
    return Optional.empty();
  }
}
