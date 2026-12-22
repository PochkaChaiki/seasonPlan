package com.seasonplan.pollen.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

/** An immutable authoritative Pollen Tree snapshot, never a local reservation update. */
public record PollenUsage(
    UUID reservationId, BigDecimal confirmedGrams, BigDecimal actualGrams, String sourceVersion) {
  /** Initializes the pollen usage and validates its inputs. */
  public PollenUsage {
    Objects.requireNonNull(reservationId);
    Objects.requireNonNull(confirmedGrams);
    Objects.requireNonNull(actualGrams);
    if (confirmedGrams.signum() <= 0
        || actualGrams.signum() < 0
        || sourceVersion == null
        || sourceVersion.isBlank()) {
      throw new IllegalArgumentException("valid authoritative pollen totals are required");
    }
    try {
      confirmedGrams = confirmedGrams.setScale(3, RoundingMode.UNNECESSARY);
    } catch (ArithmeticException error) {
      throw new IllegalArgumentException("confirmed grams must be exact to 0.001 grams", error);
    }
    actualGrams = actualGrams.setScale(3, RoundingMode.HALF_UP);
  }

  /** Returns the variance. */
  public BigDecimal variance() {
    return actualGrams.subtract(confirmedGrams);
  }

  /** Returns the consumption ratio. */
  public BigDecimal consumptionRatio() {
    return actualGrams.divide(confirmedGrams, 4, RoundingMode.HALF_UP);
  }
}
