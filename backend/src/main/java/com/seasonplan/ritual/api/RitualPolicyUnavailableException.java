package com.seasonplan.ritual.api;

public final class RitualPolicyUnavailableException extends RuntimeException {
  public RitualPolicyUnavailableException() {
    super("ritual-launch-authority-v1 unavailable");
  }
}
