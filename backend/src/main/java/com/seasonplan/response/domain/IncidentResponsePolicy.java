package com.seasonplan.response.domain;

import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Incident/correction invariants, evaluated from already loaded facts. */
public final class IncidentResponsePolicy {
  private IncidentResponsePolicy() {}

  /** Reports whether the incident response has a critical. */
  public static boolean hasCritical(List<MagicIncident> incidents) {
    return incidents.stream().anyMatch(MagicIncident::critical);
  }

  /** Checks the mutable season before allowing the operation. */
  public static void requireMutableSeason(SeasonPlanStatus status) {
    if (!EnumSet.of(SeasonPlanStatus.RITUAL_READY, SeasonPlanStatus.ACTIVE).contains(status)) {
      reject("status", "operation is not allowed in " + status);
    }
  }

  /** Checks the override reason before allowing the operation. */
  public static void requireOverrideReason(String reason) {
    if (reason == null || reason.isBlank()) {
      reject("reason", "severity override requires a reason");
    }
  }

  /** Checks the incident plan before allowing the operation. */
  public static void requireIncidentPlan(UUID planId, MagicIncident incident) {
    if (!incident.seasonPlanId().equals(planId)) {
      reject("incident", "incident belongs to another plan");
    }
  }

  /** Checks the correction plan before allowing the operation. */
  public static void requireCorrectionPlan(UUID planId, CorrectionAction correction) {
    if (!correction.seasonPlanId().equals(planId)) {
      reject("correction", "correction belongs to another plan");
    }
  }

  /** Checks the metric correction scope before allowing the operation. */
  public static void requireMetricCorrectionScope(
      UUID planId, UUID incidentId, CorrectionAction correction) {
    requireCorrectionPlan(planId, correction);
    if (!Objects.equals(incidentId, correction.incidentId())) {
      reject("correction", "correction belongs to a different incident scope");
    }
  }

  /** Checks the resolvable before allowing the operation. */
  public static void requireResolvable(UUID id, List<CorrectionAction> actions) {
    if (actions.stream().anyMatch(action -> id.equals(action.incidentId()) && !action.terminal())) {
      reject("correctionActions", "linked correction actions are incomplete");
    }
  }

  /** Returns the correction recipients. */
  public static Set<String> correctionRecipients(String owner) {
    return Set.of(owner);
  }

  /** Returns the incident recipients. */
  public static Set<String> incidentRecipients() {
    return Set.of("CHIEF_GUARDIAN", "MAGIC_ANOMALY_CONTROLLER");
  }

  /** Returns the overdue recipients. */
  public static Set<String> overdueRecipients(String owner) {
    return Set.copyOf(List.of("CHIEF_GUARDIAN", "MAGIC_ANOMALY_CONTROLLER", owner));
  }

  /** Returns the escalation level. */
  public static long escalationLevel(CorrectionAction action, Instant now) {
    return Duration.between(action.deadline(), now).toDays() + 1;
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
