package com.seasonplan.work.api;

import com.seasonplan.shared.domain.DomainValidationException;
import java.util.*;

public final class WorkPolicyUnavailableException extends DomainValidationException {
  private final String policy;

  public WorkPolicyUnavailableException(String policy) {
    super(Map.of("policy", List.of("policy unavailable: " + policy)));
    this.policy = policy;
  }

  public String policy() {
    return policy;
  }
}
