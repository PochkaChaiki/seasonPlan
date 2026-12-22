package com.seasonplan.season.domain;

import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import com.seasonplan.season.api.ResourceEvidenceSource.Reservation;
import com.seasonplan.season.api.ResourceEvidenceSource.Status;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.shared.domain.ValidationSupport;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Planning and review decisions. All facts are supplied by the use case; this policy performs no
 * I/O.
 */
public final class SeasonPlanPolicy {
  /** Reports whether the caller can return for reservation rejection. */
  public static boolean canReturnForReservationRejection(SeasonPlan plan, long materialRevision) {
    return materialRevision == plan.materialRevision()
        && plan.status() == SeasonPlanStatus.SUBMITTED;
  }

  /** Checks that the rejection belongs to the current submission interval. */
  public static boolean currentReservationRejection(
      com.seasonplan.season.api.ReservationRejection.Evidence evidence,
      java.time.Instant submission,
      java.time.Instant lastReturn) {
    return submission != null
        && evidence.rejectedOperationAt().isAfter(submission)
        && (lastReturn == null
            || evidence.requestedAt().isAfter(lastReturn) && submission.isAfter(lastReturn));
  }

  private SeasonPlanPolicy() {}

  /** Returns the initial readiness checklist. */
  public static List<ChecklistItem> initialReadinessChecklist() {
    return List.of(
        new ChecklistItem("calendar-reviewed", false), new ChecklistItem("roles-reviewed", false));
  }

  /** Identifies the plan owner who receives review notices. */
  public static Set<String> reviewRecipients(SeasonPlan plan) {
    return Set.of(plan.createdBy());
  }

  /** Allows only archived plans to serve as templates. */
  public static void requireTemplateSource(SeasonPlanStatus status) {
    if (status != SeasonPlanStatus.ARCHIVED) {
      reject("status", "only ARCHIVED plans can be copied as templates");
    }
  }

  /** Requires a submitted season plan before verification. */
  public static void requireVerifiable(SeasonPlan plan) {
    requireReviewStatus(plan, SeasonPlanStatus.SUBMITTED);
  }

  /** Requires a verified season plan before approval. */
  public static void requireApprovable(SeasonPlan plan) {
    requireReviewStatus(plan, SeasonPlanStatus.VERIFIED);
  }

  /** Validates the plan. */
  public static LinkedHashMap<String, List<String>> validate(
      SeasonPlan plan, List<String> calendarErrors) {
    var errors = new LinkedHashMap<String, List<String>>();
    if (plan.seasonType() == null || plan.seasonType().isBlank()) {
      ValidationSupport.add(errors, "seasonType", "season type is required");
    }
    if (plan.timeWindows().isEmpty()) {
      ValidationSupport.add(errors, "timeWindows", "at least one time window is required");
    }
    if (plan.targetTerritories().isEmpty()) {
      ValidationSupport.add(
          errors, "targetTerritories", "at least one target territory is required");
    }
    if (plan.naturalPhenomenonParameters().isEmpty()) {
      ValidationSupport.add(
          errors, "naturalPhenomenonParameters", "natural phenomenon parameters are required");
    }
    if (plan.targetClimateMetrics().isEmpty()) {
      ValidationSupport.add(errors, "targetClimateMetrics", "target climate metrics are required");
    }
    for (MetricDefinition metric : MetricDefinition.requiredPlanMetrics()) {
      if (!plan.targetClimateMetrics().containsKey(metric.key())) {
        ValidationSupport.add(
            errors, "targetClimateMetrics", "target is required for " + metric.key());
      }
    }
    for (var entry : plan.targetClimateMetrics().entrySet()) {
      boolean known =
          Arrays.stream(MetricDefinition.values())
              .anyMatch(metric -> metric.key().equals(entry.getKey()));
      if (!known || entry.getValue() == null || !Double.isFinite(entry.getValue())) {
        ValidationSupport.add(
            errors,
            "targetClimateMetrics",
            "metric targets must use catalog keys and finite values");
      }
    }
    if (plan.schedule() != null) {
      requireInterval(errors, "schedule.seasonPeriod", plan.schedule().seasonPeriod());
      requireInterval(errors, "schedule.launchWindow", plan.schedule().launchWindow());
      requireInterval(errors, "schedule.completionWindow", plan.schedule().completionWindow());
    }
    for (TimeWindow window : plan.timeWindows()) {
      if (!validInterval(window)) {
        ValidationSupport.add(errors, "timeWindows", "each time window must have start before end");
        break;
      }
    }
    var sorted =
        plan.timeWindows().stream()
            .filter(SeasonPlanPolicy::validInterval)
            .sorted(Comparator.comparing(TimeWindow::start))
            .toList();
    for (int index = 1; index < sorted.size(); index++) {
      if (sorted.get(index - 1).overlaps(sorted.get(index))) {
        ValidationSupport.add(errors, "timeWindows", "time windows must not overlap");
        break;
      }
    }
    for (String error : calendarErrors) {
      ValidationSupport.add(errors, "naturalCalendar", error);
    }
    ValidationSupport.throwIfAny(errors);
    return errors;
  }

  /** Reports whether the season plan is same untyped material. */
  public static boolean sameUntypedMaterial(SeasonPlan current, SeasonPlan proposed) {
    var material = current.materialSnapshot();
    return new MaterialParameters(
            material.seasonType(),
            material.targetTerritories(),
            material.timeWindows(),
            material.naturalPhenomenonParameters(),
            material.targetClimateMetrics())
        .equals(proposed.materialSnapshot());
  }

  private static boolean validInterval(TimeWindow window) {
    return window != null
        && window.start() != null
        && window.end() != null
        && window.start().isBefore(window.end());
  }

  private static void requireInterval(
      Map<String, List<String>> errors, String field, TimeWindow value) {
    if (!validInterval(value)) {
      ValidationSupport.add(errors, field, "Укажите интервал: начало должно быть раньше окончания");
    }
  }

  /** Rejects a proposed season window that conflicts with another plan. */
  public static void requireNoWindowConflict(SeasonPlan plan, List<SeasonPlan> otherPlans) {
    ValidationSupport.throwIfAny(
        new LinkedHashMap<>(
            educationalWindowConflicts(
                plan.windowCandidate(),
                otherPlans.stream().map(SeasonPlan::windowCandidate).toList())));
  }

  /** Returns the educational window conflicts. */
  public static Map<String, List<String>> educationalWindowConflicts(
      SeasonWindowCandidate plan, List<SeasonWindowCandidate> otherPlans) {
    var applicable =
        EnumSet.of(
            SeasonPlanStatus.SUBMITTED,
            SeasonPlanStatus.VERIFIED,
            SeasonPlanStatus.APPROVED,
            SeasonPlanStatus.RITUAL_READY,
            SeasonPlanStatus.ACTIVE);
    var errors = new LinkedHashMap<String, List<String>>();
    for (SeasonWindowCandidate other : otherPlans) {
      if (plan.id().equals(other.id()) || !applicable.contains(other.status())) {
        continue;
      }
      for (String territory : plan.material().targetTerritories()) {
        if (territory == null) {
          continue;
        }
        String normalized = territory.trim().toLowerCase(Locale.ROOT);
        boolean shared =
            other.material().targetTerritories().stream()
                .filter(Objects::nonNull)
                .anyMatch(value -> value.trim().toLowerCase(Locale.ROOT).equals(normalized));
        if (!shared) {
          continue;
        }
        for (TimeWindow window : plan.material().timeWindows()) {
          for (TimeWindow otherWindow : other.material().timeWindows()) {
            if (window.overlaps(otherWindow)) {
              ValidationSupport.add(
                  errors,
                  "targetTerritories",
                  "territory "
                      + normalized
                      + " conflicts with plan "
                      + other.id()
                      + " window "
                      + otherWindow);
            }
          }
        }
      }
    }
    return errors;
  }

  /** Checks the catalog season before allowing the operation. */
  public static void requireCatalogSeason(
      SeasonPlan plan, ExecutionRuleSnapshot rules, boolean pinned) {
    if (rules == null) {
      reject(
          "executionRules",
          "Legacy plan has no pinned execution rules; operator remediation required");
    }
    if (!rules.seasons().containsKey(plan.seasonType())) {
      reject(
          "seasonType",
          pinned
              ? "season type is not present in pinned execution catalog"
              : "season type is not present in the execution catalog");
    }
  }

  private static void requireReviewStatus(SeasonPlan plan, SeasonPlanStatus required) {
    if (plan.status() != required) {
      reject(
          "status",
          "only "
              + required
              + " plans can be "
              + (required == SeasonPlanStatus.SUBMITTED ? "verified" : "approved"));
    }
  }

  /** Checks the reservation before allowing the operation. */
  public static Reservation requireReservation(UUID planId, Optional<Reservation> latest) {
    if (latest.isEmpty() || !planId.equals(latest.get().seasonPlanId())) {
      throw invalidPollen();
    }
    return latest.orElseThrow();
  }

  /** Requires the latest provider-backed reservation to be confirmed. */
  public static void requireFundingForApproval(
      UUID planId, long materialRevision, Reservation latest, Optional<Reservation> confirmed) {
    if (latest.status() != Status.CONFIRMED
        || !planId.equals(latest.seasonPlanId())
        || !currentResource(latest, materialRevision)
        || confirmed
            .filter(
                value ->
                    value.status() == Status.CONFIRMED
                        && planId.equals(value.seasonPlanId())
                        && currentResource(value, materialRevision)
                        && value.id().equals(latest.id()))
            .isEmpty()) {
      throw invalidPollen();
    }
  }

  private static boolean currentResource(Reservation value, long revision) {
    return !value.unresolvedOperation()
        && value.materialRevision() != null
        && value.materialRevision() == revision;
  }

  /** Returns the readiness errors. */
  public static Map<String, List<String>> readinessErrors(List<String> blockers) {
    var errors = new LinkedHashMap<String, List<String>>();
    for (String blocker : blockers) {
      ValidationSupport.add(errors, blocker, "readiness requirement is not satisfied");
    }
    return errors;
  }

  /** Rejects readiness when any required check has failed. */
  public static void requireReady(Map<String, List<String>> errors) {
    ValidationSupport.throwIfAny(new LinkedHashMap<>(errors));
  }

  private static DomainValidationException invalidPollen() {
    return new DomainValidationException(
        Map.of("pollenReservation", List.of("confirmed pollen reservation is required")));
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
