package com.seasonplan.work.api;

import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/** Signals a failure concerning work policy unavailable. */
public final class WorkPolicyUnavailableException extends DomainValidationException {
  private final String policy;

  /** Creates a work policy unavailable exception with the supplied policy. */
  public WorkPolicyUnavailableException(String policy) {
    super(Map.of("policy", List.of("policy unavailable: " + policy)));
    this.policy = policy;
  }

  /** Returns the policy. */
  public String policy() {
    return policy;
  }
}
