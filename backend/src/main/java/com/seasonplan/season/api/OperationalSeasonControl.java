package com.seasonplan.season.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Explicit season decisions. Operational evidence is read from owners, never supplied by HTTP. */
public interface OperationalSeasonControl {
  /** Allowed kind values for operational season control. */
  enum Kind {
    ENTER_CORRECTION,
    STABILIZE,
    RESUME,
    RECOVER_TO_ACTIVE,
    RECOVER_TO_CORRECTION,
    CANCEL
  }

  /** Command for operational season control. */
  record Command(
      UUID operationId,
      UUID planId,
      UUID editVersion,
      Kind kind,
      String reason,
      UUID stabilizationId) {
    public Command {
      if (operationId == null) {
        reject("operationId", "operation identity is required");
      }
      if (planId == null) {
        reject("planId", "season identity is required");
      }
      if (editVersion == null) {
        reject("editVersion", "season snapshot identity is required");
      }
      if (kind == null) {
        reject("kind", "explicit decision is required");
      }
      text(reason, "reason");
      boolean requiresCheck =
          kind == Kind.RESUME
              || kind == Kind.RECOVER_TO_ACTIVE
              || kind == Kind.RECOVER_TO_CORRECTION;
      if (requiresCheck != (stabilizationId != null)) {
        reject(
            "stabilizationId",
            "this command requires exactly the applicable stabilization reference");
      }
    }
  }

  /** Reading for operational season control. */
  record Reading(
      UUID id,
      String territory,
      String metric,
      String unit,
      BigDecimal value,
      BigDecimal target,
      Instant observedAt,
      Long targetRevision,
      String policyVersion,
      boolean deviating,
      boolean critical) {
    public Reading {
      value = value.stripTrailingZeros();
      target = target.stripTrailingZeros();
    }
  }

  /** Incident for operational season control. */
  record Incident(
      UUID id,
      String type,
      String severity,
      String status,
      boolean critical,
      String cause,
      String consequences) {}

  /** Correction for operational season control. */
  record Correction(
      UUID id,
      UUID incidentId,
      String status,
      String description,
      String owner,
      Instant deadline) {}

  /** Ritual for operational season control. */
  record Ritual(UUID id, String outcome, Instant endedAt) {}

  /** Resource clearance for operational season control. */
  record ResourceClearance(String providerVersion, String receiptId, boolean clear) {
    public ResourceClearance {
      text(providerVersion, "providerVersion");
      text(receiptId, "receiptId");
    }
  }

  /** Evidence used to verify operational season control. */
  record Evidence(
      List<Reading> readings,
      List<Incident> incidents,
      List<Correction> corrections,
      List<Ritual> rituals,
      ResourceClearance resourceClearance) {
    public Evidence {
      readings = readings.stream().sorted(Comparator.comparing(Reading::id)).toList();
      incidents = incidents.stream().sorted(Comparator.comparing(Incident::id)).toList();
      corrections = corrections.stream().sorted(Comparator.comparing(Correction::id)).toList();
      rituals = rituals.stream().sorted(Comparator.comparing(Ritual::id)).toList();
    }
  }

  /** Outcome and supporting details of the operational season control check. */
  record Decision(boolean allowed, String policyVersion, String rationale) {
    public Decision {
      text(policyVersion, "policyVersion");
      text(rationale, "rationale");
    }
  }

  /** Persisted receipt phases, including historical tokens that are not live lifecycle states. */
  enum ReceiptPhase {
    DRAFT,
    SUBMITTED,
    VERIFIED,
    APPROVED,
    RITUAL_READY,
    ACTIVE,
    COMPLETED,
    ARCHIVED,
    CORRECTION,
    EMERGENCY,
    CANCELLED
  }

  /** Recorded outcome of operational season control. */
  record Receipt(
      Command command,
      UUID actorId,
      Instant recordedAt,
      long materialRevision,
      ReceiptPhase before,
      ReceiptPhase after,
      UUID resultingVersion,
      Evidence evidence,
      Decision decision) {}

  /** Executes the supplied operational season control operation. */
  Receipt execute(Command command, CurrentActor actor);

  private static void text(String value, String field) {
    if (value == null || value.isBlank() || value.length() > 4000) {
      reject(field, "nonblank value of at most 4000 characters required");
    }
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
