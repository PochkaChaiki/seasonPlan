package com.seasonplan.reporting.domain;

import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Report version selection, canonical source snapshots and approval/archive decisions. */
public final class ReportPolicy {
  private ReportPolicy() {}

  /** Checks the generation state before allowing the operation. */
  public static void requireGenerationState(SeasonPlanStatus status) {
    requireState(status, SeasonPlanStatus.ACTIVE, SeasonPlanStatus.COMPLETED);
  }

  /** Checks the approval state before allowing the operation. */
  public static void requireApprovalState(SeasonPlanStatus status) {
    requireState(status, SeasonPlanStatus.ACTIVE, SeasonPlanStatus.COMPLETED);
  }

  /** Checks the archive state before allowing the operation. */
  public static void requireArchiveState(SeasonPlanStatus status) {
    requireState(status, SeasonPlanStatus.COMPLETED);
  }

  private static void requireState(SeasonPlanStatus status, SeasonPlanStatus... allowed) {
    if (Arrays.stream(allowed).noneMatch(value -> value == status)) {
      reject("status", "operation is not allowed in " + status);
    }
  }

  /** Checks the latest draft before allowing the operation. */
  public static void requireLatestDraft(UUID selected, SeasonReport latest) {
    if (!latest.id().equals(selected)) {
      reject("report", "only the latest draft can be approved");
    }
  }

  /** Checks the approvable snapshot before allowing the operation. */
  public static void requireApprovableSnapshot(SeasonReport.Snapshot current, SeasonReport draft) {
    if (!current.blockers().isEmpty()) {
      reject("completion", String.join(", ", current.blockers()));
    }
    if (!current.equals(draft.snapshot())) {
      reject("report", "source data changed; regenerate the report");
    }
  }

  /** Reports whether completion is required. */
  public static boolean requiresCompletion(SeasonPlanStatus status) {
    return status == SeasonPlanStatus.ACTIVE;
  }

  /** Checks for no critical for archive before allowing the operation. */
  public static void requireNoCriticalForArchive(List<MagicIncident> incidents) {
    if (incidents.stream().anyMatch(MagicIncident::critical)) {
      reject("incidents", "critical incident blocks archival");
    }
  }

  /** Checks the latest approved revision before allowing the operation. */
  public static void requireLatestApprovedRevision(
      SeasonReport approved, Optional<SeasonReport> draft) {
    if (draft.filter(value -> value.version() > approved.version()).isPresent()) {
      reject("report", "the latest report revision must be approved before archival");
    }
  }

  /** Selects the current. */
  public static Optional<SeasonReport> selectCurrent(
      Optional<SeasonReport> draft, Optional<SeasonReport> approved) {
    return draft
        .filter(value -> approved.isEmpty() || value.version() > approved.get().version())
        .or(() -> approved);
  }

  /** Checks approved and returns the season report. */
  public static SeasonReport requireApproved(Optional<SeasonReport> report) {
    if (report.isEmpty() || report.get().status() != SeasonReport.Status.APPROVED) {
      reject("report", "an approved stored snapshot is required");
    }
    return report.orElseThrow();
  }

  /** Returns the historical report. */
  public static List<SeasonReport> historical(
      List<SeasonReport> reports, String catalogVersion, int currentYear) {
    return reports.stream()
        .filter(
            report ->
                report.status() == SeasonReport.Status.APPROVED
                    && report.snapshot().catalogVersion().equals(catalogVersion))
        .filter(
            report -> {
              int year = report.approvedAt().atZone(ZoneOffset.UTC).getYear();
              return year >= currentYear - 3 && year < currentYear;
            })
        .sorted(Comparator.comparing(SeasonReport::approvedAt).thenComparing(SeasonReport::id))
        .toList();
  }

  /** Returns the snapshot for report. */
  public static SeasonReport.Snapshot snapshot(
      SeasonFacts plan,
      String version,
      List<SeasonReport.TaskResult> tasks,
      List<ClimateMetric> metrics,
      List<MagicIncident> incidents,
      List<CorrectionAction> actions,
      List<RitualSession> rituals,
      PollenUsage pollen) {
    return new SeasonReport.Snapshot(
        plan.seasonType(),
        version,
        plan.targetTerritories(),
        plan.naturalPhenomenonParameters(),
        plan.targetClimateMetrics(),
        tasks.stream().sorted(Comparator.comparing(SeasonReport.TaskResult::id)).toList(),
        metrics.stream().sorted(Comparator.comparing(ClimateMetric::id)).toList(),
        incidents.stream().sorted(Comparator.comparing(MagicIncident::id)).toList(),
        actions.stream().sorted(Comparator.comparing(CorrectionAction::id)).toList(),
        rituals.stream().sorted(Comparator.comparing(RitualSession::id)).toList(),
        pollen,
        plan.materialRevision());
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
