package com.seasonplan.shared.domain;

import java.util.List;
import java.util.Map;

/** Signals a failure concerning domain validation. */
public class DomainValidationException extends RuntimeException {
  private final Map<String, List<String>> fieldErrors;

  /** Creates a domain validation exception with the supplied field errors. */
  public DomainValidationException(Map<String, List<String>> fieldErrors) {
    super("domain validation failed");
    this.fieldErrors = Map.copyOf(fieldErrors);
  }

  /** Returns the field errors. */
  public Map<String, List<String>> fieldErrors() {
    return fieldErrors;
  }
}
