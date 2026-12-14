package io.corenexus.orderfulfill.service;

import java.util.Optional;

/**
 * Strategy for claiming an available network resource with profile-optimized concurrency control.
 */
public interface ResourceClaimStrategy {

  Optional<String> claimFirstAvailable(String resourceType, String targetStatus, String orderNo);
}
