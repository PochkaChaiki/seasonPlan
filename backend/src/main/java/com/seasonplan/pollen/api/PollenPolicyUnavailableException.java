package com.seasonplan.pollen.api;

/** Signals a failure concerning pollen policy unavailable. */
public final class PollenPolicyUnavailableException extends RuntimeException {
  private final String policy;

  /** Creates a pollen policy unavailable exception with the supplied policy. */
  public PollenPolicyUnavailableException(String policy) {
    super("Approved pollen rule or provider capability required: " + policy);
    this.policy = policy;
  }

  /** Returns the policy. */
  public String policy() {
    return policy;
  }
}
