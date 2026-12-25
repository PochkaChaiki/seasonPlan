package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.pollen.domain.PollenUsage;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Outbound client contract used only behind PollenService, never directly by other use cases. The
 * provider owns stock, reservations and consumption. SeasonPlan never persists reservation state.
 */
public interface PollenTreeClient {
  /** Summary for Pollen Tree client. */
  record Summary(
      UUID reservationId, BigDecimal confirmedGrams, BigDecimal actualGrams, String version) {
    public Summary {
      PollenUsage usage = new PollenUsage(reservationId, confirmedGrams, actualGrams, version);
      confirmedGrams = usage.confirmedGrams();
      actualGrams = usage.actualGrams();
    }

    public PollenUsage snapshot() {
      return new PollenUsage(reservationId, confirmedGrams, actualGrams, version);
    }
  }

  /** Cancellation clearance for Pollen Tree client. */
  record CancellationClearance(
      UUID planId, String providerVersion, String receiptId, boolean clear) {
    public CancellationClearance {
      java.util.Objects.requireNonNull(planId);
      if (providerVersion == null
          || providerVersion.isBlank()
          || receiptId == null
          || receiptId.isBlank()) {
        throw new IllegalArgumentException("Authoritative cancellation evidence required");
      }
    }
  }

  /**
   * No open, allocated, pending or unresolved agreements. An ordinary not-found does not provide
   * this evidence.
   */
  default Optional<CancellationClearance> cancellationClearance(UUID planId) {
    return Optional.empty();
  }

  /** Plan-wide clearance for draft deletion; ordinary reservation lookups do not prove it. */
  default Optional<CancellationClearance> draftDeletionClearance(UUID planId) {
    return cancellationClearance(planId);
  }

  /** Returns the amendment client. */
  default Optional<PollenAmendmentClient> amendmentClient() {
    return Optional.empty();
  }

  /** Returns the capacity for Pollen Tree. */
  PollenCapacity capacity();

  /** Finds a pollen reservation by ID. */
  Optional<PollenReservation> findById(UUID reservationId);

  /** Finds the latest pollen reservation by season plan ID. */
  Optional<PollenReservation> findLatestBySeasonPlanId(UUID seasonPlanId);

  /** Latest non-superseded confirmed record; rejected replacements do not supersede it. */
  Optional<PollenReservation> findAuthoritativeConfirmedBySeasonPlanId(UUID seasonPlanId);

  /**
   * Optional read-only correlation lookup. Empty means UNKNOWN, never permission to repeat a
   * mutation.
   */
  default Optional<PollenReservation> lookupRequest(UUID providerRequestId) {
    return Optional.empty();
  }

  /**
   * Legacy implementations accept only exact whole grams; decimal implementations override this.
   */
  default PollenReservation requestReservation(
      UUID seasonPlanId, UUID requestId, BigDecimal amount, String actorId) {
    return requestReservation(
        seasonPlanId, requestId, legacyGrams(amount, "requestedAmount"), actorId);
  }

  /** Same requestId/payload reuses the external reservation; changed payloads are rejected. */
  PollenReservation requestReservation(
      UUID seasonPlanId, UUID requestId, int requestedAmount, String actorId);

  /** Legacy implementations fail closed rather than round fractional confirmation evidence. */
  default PollenReservation confirmReservation(
      UUID id, BigDecimal amount, String comment, String actorId) {
    return confirmReservation(id, legacyGrams(amount, "confirmedAmount"), comment, actorId);
  }

  /**
   * Identical terminal decisions replay without another allocation; changed payloads are rejected.
   */
  PollenReservation confirmReservation(
      UUID reservationId, int confirmedAmount, String comment, String actorId);

  private static int legacyGrams(BigDecimal amount, String field) {
    try {
      return amount.intValueExact();
    } catch (ArithmeticException unsupportedAmount) {
      throw new PollenProviderRejectedException(
          java.util.Map.of(field, java.util.List.of("Provider accepts exact whole grams only")));
    }
  }

  /** Rejects the reservation. */
  PollenReservation rejectReservation(UUID reservationId, String comment, String actorId);

  /** Supported values for event lookup status. */
  enum EventLookupStatus {
    ACCEPTED,
    ABSENT,
    UNKNOWN
  }

  /** Event lookup for Pollen Tree client. */
  record EventLookup(
      EventLookupStatus status, com.seasonplan.pollen.domain.ConsumptionIntent.Receipt receipt) {
    public EventLookup {
      if ((status == EventLookupStatus.ACCEPTED) != (receipt != null)) {
        throw new IllegalArgumentException("lookup evidence mismatch");
      }
    }
  }

  /** Exact event only. ABSENT is never permission to redispatch an existing journal intent. */
  default EventLookup lookupConsumption(UUID planId, UUID clientEventId) {
    return new EventLookup(EventLookupStatus.UNKNOWN, null);
  }

  /** Returns the summary. */
  Optional<Summary> summary(UUID planId);

  /**
   * Provider deduplicates by (planId, clientEventId), rejects changed retry amounts and returns the
   * ORIGINAL event's post-consumption snapshot, even after subsequent consumption.
   */
  Summary recordConsumption(UUID planId, UUID clientEventId, BigDecimal grams);
}
