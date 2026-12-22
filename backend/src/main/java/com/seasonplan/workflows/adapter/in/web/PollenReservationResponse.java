package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import java.math.BigDecimal;
import java.util.UUID;

record PollenReservationResponse(
    UUID id,
    UUID seasonPlanId,
    BigDecimal requestedAmount,
    BigDecimal confirmedAmount,
    PollenReservationStatus status,
    String comment,
    String confirmedBy) {
  static PollenReservationResponse from(ReservationFacts reservation) {
    return new PollenReservationResponse(
        reservation.id(),
        reservation.seasonPlanId(),
        reservation.requestedAmount(),
        reservation.confirmedAmount(),
        reservation.status(),
        reservation.comment(),
        reservation.confirmedBy());
  }
}
