package com.seasonplan.shared.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared helpers for validation. */
public final class ValidationSupport {
  private ValidationSupport() {}

  /** Adds the validation support. */
  public static void add(Map<String, List<String>> errors, String field, String message) {
    errors.computeIfAbsent(field, ignored -> new ArrayList<>()).add(message);
  }

  /** Raises a validation error if any fields failed validation. */
  public static void throwIfAny(LinkedHashMap<String, List<String>> errors) {
    if (!errors.isEmpty()) {
      throw new DomainValidationException(errors);
    }
  }
}
