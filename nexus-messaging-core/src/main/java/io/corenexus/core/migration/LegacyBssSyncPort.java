package io.corenexus.core.migration;

/**
 * Anti-Corruption Layer port for synchronizing or mirroring orders during legacy BSS cutover phases.
 */
public interface LegacyBssSyncPort {

  void mirrorOrderToBss(String orderNo, String orderType, String orderStatus);
}
