package com.seasonplan.pollen.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Resource snapshots and explicitly versioned decisions; stock and usage remain provider-owned. */
public interface PollenResources {
  /** Calculate for pollen resources. */
  record Calculate(UUID operationId, UUID planId, long materialRevision) {
    public Calculate {
      required(operationId, "operationId");
      required(planId, "planId");
      if (materialRevision < 1) {
        reject("materialRevision");
      }
    }
  }

  /** Historical usage for pollen resources. */
  record HistoricalUsage(
      UUID planId,
      UUID reportId,
      Instant approvedAt,
      long materialRevision,
      String seasonType,
      List<String> territories,
      PollenUsage usage) {
    public HistoricalUsage {
      Objects.requireNonNull(planId);
      Objects.requireNonNull(reportId);
      Objects.requireNonNull(approvedAt);
      Objects.requireNonNull(seasonType);
      Objects.requireNonNull(usage);
      territories = List.copyOf(territories);
      if (materialRevision < 1) {
        reject("historicalMaterialRevision");
      }
    }
  }

  /** Demand input for pollen resources. */
  record DemandInput(SeasonFacts plan, List<HistoricalUsage> history) {
    public DemandInput {
      Objects.requireNonNull(plan);
      history = history.stream().sorted(Comparator.comparing(HistoricalUsage::reportId)).toList();
    }
  }

  /** Estimate for pollen resources. */
  record Estimate(BigDecimal grams, String policyVersion) {
    public Estimate {
      if (grams == null || grams.signum() <= 0) {
        reject("demandGrams");
      }
      text(policyVersion, "policyVersion");
    }

    public Estimate(int grams, String policyVersion) {
      this(BigDecimal.valueOf(grams), policyVersion);
    }
  }

  /** Calculation for pollen resources. */
  record Calculation(
      Calculate command,
      DemandInput input,
      Estimate estimate,
      UUID actorId,
      Instant calculatedAt) {}

  /** Amend for pollen resources. */
  record Amend(
      UUID operationId,
      UUID planId,
      UUID reservationId,
      BigDecimal requestedAmount,
      String reason) {
    /** Preserves whole-gram callers while storing decimal evidence. */
    public Amend(
        UUID operationId, UUID planId, UUID reservationId, int requestedAmount, String reason) {
      this(operationId, planId, reservationId, BigDecimal.valueOf(requestedAmount), reason);
    }

    public Amend {
      required(operationId, "operationId");
      required(planId, "planId");
      required(reservationId, "reservationId");
      requestedAmount =
          com.seasonplan.pollen.domain.PollenConsumptionPolicy.reservationGrams(
              requestedAmount, "requestedAmount");
      text(reason, "reason");
    }
  }

  /** Supported values for amendment mode. */
  enum AmendmentMode {
    IN_PLACE_PENDING,
    ATOMIC_PENDING_REPLACEMENT
  }

  /** Supported values for operation kind. */
  enum OperationKind {
    REQUEST,
    CONFIRM,
    REJECT,
    AMEND,
    CONSUME
  }

  /** Supported values for operation state. */
  enum OperationState {
    DISPATCHED,
    UNKNOWN,
    RECEIVED,
    APPLIED,
    OBSOLETE,
    QUARANTINED,
    DENIED
  }

  /** Operation for pollen resources. */
  record Operation(
      UUID id,
      UUID planId,
      long materialRevision,
      OperationKind kind,
      OperationState state,
      Instant createdAt,
      UUID reservationId,
      String policyVersion,
      String capabilityVersion) {}

  /** Amended for pollen resources. */
  record Amended(Operation operation, ReservationFacts reservation) {}

  /** Resources for pollen resources. */
  record Resources(
      UUID planId,
      long materialRevision,
      ReservationFacts latest,
      ReservationFacts authoritativeConfirmed,
      UUID unresolvedOperationId) {}

  /** Clearance for pollen resources. */
  record Clearance(String providerVersion, String receiptId, boolean clear) {}

  /** Returns the cancellation clearance. */
  Optional<Clearance> cancellationClearance(UUID planId);

  /** Calculates the pollen resources. */
  Calculation calculate(Calculate command, CurrentActor actor);

  /** Amends the pollen resources. */
  Amended amend(Amend command, CurrentActor actor);

  /** Returns the operation. */
  Operation operation(UUID planId, UUID operationId);

  /** Returns the resources. */
  Resources resources(UUID planId);

  /** Returns the capacity for pollen resources. */
  PollenCapacity capacity();

  private static void required(Object value, String field) {
    if (value == null) {
      reject(field);
    }
  }

  private static void text(String value, String field) {
    if (value == null || value.isBlank() || value.length() > 4000) {
      reject(field);
    }
  }

  private static void reject(String field) {
    throw new DomainValidationException(Map.of(field, List.of("Invalid " + field)));
  }
}
