package com.seasonplan.season.api;

/** Signals a failure concerning operational policy unavailable. */
public final class OperationalPolicyUnavailableException extends RuntimeException {
  private final String policy;

  /** Creates an operational policy unavailable exception with the supplied policy. */
  public OperationalPolicyUnavailableException(String policy) {
    super("Approved operational policy or evidence required: " + policy);
    this.policy = policy;
  }

  /** Returns the policy. */
  public String policy() {
    return policy;
  }
}
