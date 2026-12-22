package com.seasonplan.pollen.domain;

import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Pure limited-resource check used by the educational provider; not an application stock ledger.
 */
public final class PollenCapacityPolicy {
  private PollenCapacityPolicy() {}

  /** Computes unallocated pollen from capacity and confirmed reservations. */
  public static BigDecimal available(BigDecimal total, Collection<PollenReservation> reservations) {
    BigDecimal reserved =
        reservations.stream()
            .filter(value -> value.status() == PollenReservationStatus.CONFIRMED)
            .map(PollenReservation::confirmedAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    return total.subtract(reserved);
  }

  /** Rejects a pollen amount greater than the available capacity. */
  public static void requireAvailable(BigDecimal amount, String field, BigDecimal available) {
    amount = PollenConsumptionPolicy.reservationGrams(amount, field);
    if (amount.compareTo(available) > 0) {
      throw new DomainValidationException(
          Map.of(field, List.of("insufficient Pollen Tree capacity")));
    }
  }
}
