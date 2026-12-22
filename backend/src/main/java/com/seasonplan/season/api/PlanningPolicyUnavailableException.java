package com.seasonplan.season.api;

/** Signals a failure concerning planning policy unavailable. */
public final class PlanningPolicyUnavailableException extends RuntimeException {
  private final String policy;

  /** Creates a planning policy unavailable exception with the supplied policy. */
  public PlanningPolicyUnavailableException(String policy) {
    super("Approved planning policy required: " + policy);
    this.policy = policy;
  }

  /** Returns the policy. */
  public String policy() {
    return policy;
  }
}
