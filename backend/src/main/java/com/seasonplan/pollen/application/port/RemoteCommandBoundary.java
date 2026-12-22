package com.seasonplan.pollen.application.port;

/**
 * Technical guard implemented by infrastructure: no ambient DB transaction may span provider
 * mutation.
 */
@FunctionalInterface
public interface RemoteCommandBoundary {
  /** Rejects provider mutations while a local command transaction is active. */
  void requireOutsideTransaction();
}
