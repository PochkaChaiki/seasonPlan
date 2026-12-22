package com.seasonplan.pollen.domain;

import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Existing consumption and warning rules, independent of the resource provider. */
public final class PollenConsumptionPolicy {
  private PollenConsumptionPolicy() {}

  /** Checks the consumption state before allowing the operation. */
  public static void requireConsumptionState(com.seasonplan.season.domain.SeasonPlanStatus status) {
    if (!eligible(status)) {
      throw new DomainValidationException(
          Map.of("status", List.of("operation is not allowed in " + status)));
    }
  }

  /** Reports whether the pollen consumption is eligible. */
  public static boolean eligible(com.seasonplan.season.domain.SeasonPlanStatus status) {
    return status == com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE;
  }

  /** Checks the agreement before allowing the operation. */
  public static void requireAgreement(UUID reservationId) {
    if (reservationId == null) {
      throw new DomainValidationException(
          Map.of("pollenReservation", List.of("confirmed pollen reservation is required")));
    }
  }

  /** Warning for pollen consumption policy. */
  public record Warning(String threshold, boolean escalated) {}

  /** Requires a positive pollen amount at a supported precision. */
  public static void requirePositive(int amount, String field) {
    if (amount <= 0) {
      throw new DomainValidationException(Map.of(field, List.of("amount must be positive")));
    }
  }

  /** Exact reservation grams, with one canonical spelling for replay and legacy request keys. */
  public static BigDecimal reservationGrams(Number grams, String field) {
    if (grams == null) {
      throw new DomainValidationException(Map.of(field, List.of("amount is required")));
    }
    BigDecimal amount =
        grams instanceof BigDecimal decimal ? decimal : new BigDecimal(grams.toString());
    try {
      amount.setScale(3, RoundingMode.UNNECESSARY);
    } catch (ArithmeticException error) {
      throw new DomainValidationException(
          Map.of(field, List.of("amount must be exact to 0.001 grams")));
    }
    if (amount.signum() <= 0) {
      throw new DomainValidationException(Map.of(field, List.of("amount must be positive")));
    }
    amount = amount.stripTrailingZeros();
    return amount.setScale(Math.max(0, amount.scale()));
  }

  /** Normalizes the grams. */
  public static BigDecimal normalize(BigDecimal grams) {
    BigDecimal amount = Objects.requireNonNull(grams).setScale(3, RoundingMode.HALF_UP);
    if (amount.signum() <= 0) {
      throw new IllegalArgumentException("consumption grams must be positive after rounding");
    }
    return amount;
  }

  /** Returns the warnings. */
  public static List<Warning> warnings(PollenUsage usage) {
    var result = new ArrayList<Warning>();
    if (usage.actualGrams().compareTo(usage.confirmedGrams().multiply(new BigDecimal("0.8")))
        >= 0) {
      result.add(new Warning("80", false));
    }
    if (usage.actualGrams().compareTo(usage.confirmedGrams()) >= 0) {
      result.add(new Warning("100", false));
    }
    if (usage.actualGrams().compareTo(usage.confirmedGrams()) > 0) {
      result.add(new Warning("OVER_100", true));
    }
    return List.copyOf(result);
  }

  /** Returns the recipients. */
  public static Set<String> recipients(Warning warning) {
    return warning.escalated()
        ? Set.of("POLLEN_GUARDIAN", "TALENT_COORDINATOR", "CHIEF_GUARDIAN")
        : Set.of("POLLEN_GUARDIAN", "TALENT_COORDINATOR");
  }
}
