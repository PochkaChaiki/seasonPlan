package com.seasonplan.ritual.api;

/** Signals a failure concerning ritual policy unavailable. */
public final class RitualPolicyUnavailableException extends RuntimeException {
  /** Creates a ritual policy unavailable exception. */
  public RitualPolicyUnavailableException() {
    super("ritual-launch-authority-v1 unavailable");
  }
}
