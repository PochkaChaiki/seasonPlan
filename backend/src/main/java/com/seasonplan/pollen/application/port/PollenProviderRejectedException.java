package com.seasonplan.pollen.application.port;

import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/**
 * Authoritative provider denial BEFORE mutation, never used for transport or malformed responses.
 */
public final class PollenProviderRejectedException extends DomainValidationException {
  private final boolean capacityDeficit;

  /** Creates a pollen provider rejected exception with the supplied errors. */
  public PollenProviderRejectedException(Map<String, List<String>> errors) {
    this(errors, false);
  }

  private PollenProviderRejectedException(
      Map<String, List<String>> errors, boolean capacityDeficit) {
    super(errors);
    this.capacityDeficit = capacityDeficit;
  }

  /** Returns the insufficient capacity. */
  public static PollenProviderRejectedException insufficientCapacity(String field) {
    return new PollenProviderRejectedException(
        Map.of(field, List.of("insufficient Pollen Tree capacity")), true);
  }

  /** Reports whether the pollen provider rejected exception is capacity deficit. */
  public boolean capacityDeficit() {
    return capacityDeficit;
  }
}
