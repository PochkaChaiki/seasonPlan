package com.seasonplan.pollen.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Resource snapshots and explicitly versioned decisions; stock and usage remain provider-owned. */
public interface PollenResources {
  record Calculate(UUID operationId, UUID planId, long materialRevision) {
    public Calculate {
      required(operationId, "operationId");
      required(planId, "planId");
      if (materialRevision < 1) reject("materialRevision");
    }
  }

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
      if (materialRevision < 1) reject("historicalMaterialRevision");
    }
  }

  record DemandInput(SeasonFacts plan, List<HistoricalUsage> history) {
    public DemandInput {
      Objects.requireNonNull(plan);
      history = history.stream().sorted(Comparator.comparing(HistoricalUsage::reportId)).toList();
    }
  }

  record Estimate(BigDecimal grams, String policyVersion) {
    public Estimate {
      if (grams == null || grams.signum() <= 0) reject("demandGrams");
      text(policyVersion, "policyVersion");
    }

    public Estimate(int grams, String policyVersion) {
      this(BigDecimal.valueOf(grams), policyVersion);
    }
  }

  record Calculation(
      Calculate command,
      DemandInput input,
      Estimate estimate,
      UUID actorId,
      Instant calculatedAt) {}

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

  enum AmendmentMode {
    IN_PLACE_PENDING,
    ATOMIC_PENDING_REPLACEMENT
  }

  enum OperationKind {
    REQUEST,
    CONFIRM,
    REJECT,
    AMEND,
    CONSUME
  }

  enum OperationState {
    DISPATCHED,
    UNKNOWN,
    RECEIVED,
    APPLIED,
    OBSOLETE,
    QUARANTINED,
    DENIED
  }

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

  record Amended(Operation operation, ReservationFacts reservation) {}

  record Resources(
      UUID planId,
      long materialRevision,
      ReservationFacts latest,
      ReservationFacts authoritativeConfirmed,
      UUID unresolvedOperationId) {}

  record Clearance(String providerVersion, String receiptId, boolean clear) {}

  Optional<Clearance> cancellationClearance(UUID planId);

  Calculation calculate(Calculate command, CurrentActor actor);

  Amended amend(Amend command, CurrentActor actor);

  Operation operation(UUID planId, UUID operationId);

  Resources resources(UUID planId);

  PollenCapacity capacity();

  private static void required(Object value, String field) {
    if (value == null) reject(field);
  }

  private static void text(String value, String field) {
    if (value == null || value.isBlank() || value.length() > 4000) reject(field);
  }

  private static void reject(String field) {
    throw new DomainValidationException(Map.of(field, List.of("Invalid " + field)));
  }
}
