package com.seasonplan.reporting.domain;

import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.ritual.domain.RitualSession;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Versioned immutable report content; approval seals exactly the captured sources. */
public record SeasonReport(
    UUID id,
    UUID seasonPlanId,
    int version,
    String title,
    Snapshot snapshot,
    List<String> blockers,
    Status status,
    String createdBy,
    Instant createdAt,
    String approvedBy,
    Instant approvedAt,
    KpiEvidence kpiEvidence) {
  /** Initializes the season report and validates its inputs. */
  public SeasonReport(
      UUID id,
      UUID seasonPlanId,
      int version,
      String title,
      Snapshot snapshot,
      List<String> blockers,
      Status status,
      String createdBy,
      Instant createdAt,
      String approvedBy,
      Instant approvedAt) {
    this(
        id,
        seasonPlanId,
        version,
        title,
        snapshot,
        blockers,
        status,
        createdBy,
        createdAt,
        approvedBy,
        approvedAt,
        null);
  }

  /** Initializes the season report and validates its inputs. */
  public SeasonReport {
    Objects.requireNonNull(id);
    Objects.requireNonNull(seasonPlanId);
    Objects.requireNonNull(snapshot);
    Objects.requireNonNull(status);
    Objects.requireNonNull(createdAt);
    if (version < 1
        || title == null
        || title.isBlank()
        || createdBy == null
        || createdBy.isBlank()) {
      throw new IllegalArgumentException("report metadata is required");
    }
    blockers = List.copyOf(blockers);
    if (status == Status.APPROVED
        && (!blockers.isEmpty()
            || !snapshot.blockers().isEmpty()
            || approvedBy == null
            || approvedBy.isBlank()
            || approvedAt == null)) {
      throw new IllegalArgumentException("approval requires complete data and an approver");
    }
    if (status == Status.DRAFT && (approvedAt != null || approvedBy != null)) {
      throw new IllegalArgumentException("draft cannot be approved");
    }
  }

  /** Allowed status values for season report. */
  public enum Status {
    DRAFT,
    APPROVED
  }

  /** Completion projection of required work; independent of the legacy preparation task adapter. */
  public record TaskParticipation(
      UUID assignmentId, String participantId, String role, Instant confirmedAt) {}

  /** Outcome of task. */
  public record TaskResult(
      UUID id, String title, boolean completed, List<TaskParticipation> participants) {
    /** Initializes the task result and validates its inputs. */
    public TaskResult(UUID id, String title, boolean completed) {
      this(id, title, completed, List.of());
    }

    /** Initializes the task result and validates its inputs. */
    public TaskResult {
      Objects.requireNonNull(id);
      Objects.requireNonNull(title);
      participants = participants == null ? List.of() : List.copyOf(participants);
    }
  }

  /** Role KPI for season report. */
  public record RoleKpi(String role, String key, BigDecimal value, String unit) {
    /** Initializes the role KPI and validates its inputs. */
    public RoleKpi {
      if (role == null
          || role.isBlank()
          || key == null
          || key.isBlank()
          || value == null
          || unit == null
          || unit.isBlank()) {
        throw new IllegalArgumentException("valid role, KPI key, value and unit required");
      }
    }
  }

  /** Evidence used to verify KPI. */
  public record KpiEvidence(String policyVersion, Kpis values) {
    /** Creates a KPI evidence from the supplied policy version and values. */
    public KpiEvidence {
      if (policyVersion == null || policyVersion.isBlank() || values == null) {
        throw new IllegalArgumentException("versioned KPI results required");
      }
    }
  }

  /** KPIs for season report. */
  public record Kpis(
      BigDecimal pollenVariance,
      BigDecimal consumptionRatio,
      Map<MagicIncident.Severity, Long> incidentCounts,
      BigDecimal meanDeviation,
      long criticalDeviationCount,
      BigDecimal ritualSuccessRate,
      List<RoleKpi> roleKpis) {
    /** Initializes the KPIs and validates its inputs. */
    public Kpis(
        BigDecimal pollenVariance,
        BigDecimal consumptionRatio,
        Map<MagicIncident.Severity, Long> incidentCounts,
        BigDecimal meanDeviation,
        long criticalDeviationCount,
        BigDecimal ritualSuccessRate) {
      this(
          pollenVariance,
          consumptionRatio,
          incidentCounts,
          meanDeviation,
          criticalDeviationCount,
          ritualSuccessRate,
          List.of());
    }

    /** Initializes the KPIs and validates its inputs. */
    public Kpis {
      incidentCounts = Map.copyOf(incidentCounts);
      roleKpis = roleKpis == null ? List.of() : List.copyOf(roleKpis);
      if (roleKpis.stream().map(kpi -> List.of(kpi.role(), kpi.key())).distinct().count()
          != roleKpis.size()) {
        throw new IllegalArgumentException("duplicate KPI for role");
      }
    }
  }

  /** Point-in-time snapshot of season report. */
  public record Snapshot(
      String seasonType,
      String catalogVersion,
      List<String> territories,
      Map<String, String> phenomena,
      Map<String, Double> targets,
      List<TaskResult> tasks,
      List<ClimateMetric> metrics,
      List<MagicIncident> incidents,
      List<CorrectionAction> actions,
      List<RitualSession> rituals,
      PollenUsage pollen,
      long materialRevision) {
    /** Legacy educational snapshots have no material-revision evidence. */
    public Snapshot(
        String seasonType,
        String catalogVersion,
        List<String> territories,
        Map<String, String> phenomena,
        Map<String, Double> targets,
        List<TaskResult> tasks,
        List<ClimateMetric> metrics,
        List<MagicIncident> incidents,
        List<CorrectionAction> actions,
        List<RitualSession> rituals,
        PollenUsage pollen) {
      this(
          seasonType,
          catalogVersion,
          territories,
          phenomena,
          targets,
          tasks,
          metrics,
          incidents,
          actions,
          rituals,
          pollen,
          -1);
    }

    /** Initializes the snapshot and validates its inputs. */
    public Snapshot {
      Objects.requireNonNull(seasonType);
      if (catalogVersion == null || catalogVersion.isBlank()) {
        throw new IllegalArgumentException("catalog version required");
      }
      territories = List.copyOf(territories);
      phenomena = Map.copyOf(phenomena);
      targets = Map.copyOf(targets);
      tasks = List.copyOf(tasks);
      metrics = List.copyOf(metrics);
      incidents = List.copyOf(incidents);
      actions = List.copyOf(actions);
      rituals = List.copyOf(rituals);
    }

    /** Returns the blockers. */
    public List<String> blockers() {
      java.util.ArrayList<String> failures = new java.util.ArrayList<>();
      if (rituals.stream().noneMatch(r -> r.result() == RitualSession.Result.SUCCESS)
          || rituals.stream().anyMatch(RitualSession::inProgress)) {
        failures.add("ritual-success");
      }
      if (tasks.isEmpty() || tasks.stream().anyMatch(t -> !t.completed())) {
        failures.add("completed-tasks");
      }
      if (actions.stream().anyMatch(a -> !a.terminal())) {
        failures.add("completed-corrections");
      }
      if (incidents.stream().anyMatch(MagicIncident::critical)) {
        failures.add("critical-incidents");
      }
      if (targets.isEmpty()
          || !metrics.stream()
              .map(m -> m.definition().key())
              .toList()
              .containsAll(targets.keySet())) {
        failures.add("climate-metrics");
      }
      if (pollen == null) {
        failures.add("pollen-totals");
      }
      return List.copyOf(failures);
    }

    /** Returns the KPIs. */
    public Kpis kpis() {
      Map<MagicIncident.Severity, Long> counts = new EnumMap<>(MagicIncident.Severity.class);
      for (var severity : MagicIncident.Severity.values()) {
        counts.put(severity, incidents.stream().filter(i -> i.severity() == severity).count());
      }
      BigDecimal mean =
          metrics.isEmpty()
              ? null
              : metrics.stream()
                  .map(ClimateMetric::deviationScore)
                  .reduce(BigDecimal.ZERO, BigDecimal::add)
                  .divide(BigDecimal.valueOf(metrics.size()), 4, RoundingMode.HALF_UP);
      long completed = rituals.stream().filter(r -> !r.inProgress()).count();
      long successful =
          rituals.stream().filter(r -> r.result() == RitualSession.Result.SUCCESS).count();
      return new Kpis(
          pollen == null ? null : pollen.variance(),
          pollen == null ? null : pollen.consumptionRatio(),
          counts,
          mean,
          metrics.stream().filter(ClimateMetric::critical).count(),
          completed == 0
              ? null
              : BigDecimal.valueOf(successful)
                  .divide(BigDecimal.valueOf(completed), 4, RoundingMode.HALF_UP));
    }
  }

  /** Approves the season report. */
  public SeasonReport approve(String actorId, Instant now) {
    if (status != Status.DRAFT) {
      throw new IllegalArgumentException("approved reports are immutable");
    }
    return new SeasonReport(
        id,
        seasonPlanId,
        version,
        title,
        snapshot,
        blockers,
        Status.APPROVED,
        createdBy,
        createdAt,
        actorId,
        now,
        kpiEvidence);
  }
}
