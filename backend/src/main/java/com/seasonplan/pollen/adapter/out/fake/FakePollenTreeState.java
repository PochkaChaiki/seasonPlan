package com.seasonplan.pollen.adapter.out.fake;

import com.seasonplan.pollen.application.port.PollenAmendmentClient;
import com.seasonplan.pollen.application.port.PollenTreeClient.Summary;
import com.seasonplan.pollen.domain.ReservationReceipt;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Complete provider-owned simulator state, not reconstructed from application receipts. Reservation
 * list order is authoritative: a later confirmation of an older draft must not reorder history.
 */
public record FakePollenTreeState(
    BigDecimal capacityGrams,
    List<ReservationReceipt> reservations,
    Map<UUID, UUID> latestByPlan,
    List<Requested> requests,
    List<Amended> amendments,
    Set<UUID> retiredPending,
    List<Consumed> consumption,
    Map<UUID, BigDecimal> actualByReservation,
    long capacityVersion,
    long consumptionVersion) {
  /** Creates a detached snapshot suitable for serialization outside the engine lock. */
  public FakePollenTreeState {
    reservations = List.copyOf(reservations);
    latestByPlan = Map.copyOf(latestByPlan);
    requests = List.copyOf(requests);
    amendments = List.copyOf(amendments);
    retiredPending = Set.copyOf(retiredPending);
    consumption = List.copyOf(consumption);
    actualByReservation = Map.copyOf(actualByReservation);
  }

  /** Retains the complete request payload so changed retries cannot reuse its identity. */
  public record Requested(
      UUID requestId, UUID planId, BigDecimal amount, String actorId, UUID reservationId) {}

  /** Keeps the original pending receipt even after its replacement is confirmed. */
  public record Amended(
      PollenAmendmentClient.Request request, PollenAmendmentClient.Receipt receipt) {}

  /** Keeps the original post-event snapshot, not a later accumulated consumption total. */
  public record Consumed(UUID planId, UUID eventId, BigDecimal grams, Summary result) {}
}
