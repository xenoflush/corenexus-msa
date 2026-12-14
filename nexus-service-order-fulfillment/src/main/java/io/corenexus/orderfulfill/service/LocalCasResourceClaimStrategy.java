package io.corenexus.orderfulfill.service;

import io.corenexus.orderfulfill.domain.NetworkResourcePool;
import io.corenexus.orderfulfill.repository.NetworkResourcePoolRepository;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * Bounded Top-K optimistic CAS strategy for local/H2 development avoiding full-pool heap loads.
 */
@Component
@Profile("!docker")
@RequiredArgsConstructor
public class LocalCasResourceClaimStrategy implements ResourceClaimStrategy {

  private static final int CANDIDATE_BATCH_SIZE = 10;
  private static final int MAX_ATTEMPTS = 3;

  private final NetworkResourcePoolRepository resourcePoolRepository;

  @Override
  public Optional<String> claimFirstAvailable(String resourceType, String targetStatus, String orderNo) {
    for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
      List<NetworkResourcePool> candidates = resourcePoolRepository
          .findByResourceTypeAndAllocStatusOrderByResourceIdAsc(
              resourceType, "AVAILABLE", PageRequest.of(0, CANDIDATE_BATCH_SIZE));
      if (candidates.isEmpty()) {
        return Optional.empty();
      }
      for (NetworkResourcePool candidate : candidates) {
        if (resourcePoolRepository.claimIfAvailable(candidate.getResourceId(), targetStatus, orderNo) > 0) {
          return Optional.of(candidate.getResourceId());
        }
      }
    }
    return Optional.empty();
  }
}
