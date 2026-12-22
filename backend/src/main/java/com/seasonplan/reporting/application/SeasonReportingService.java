package com.seasonplan.reporting.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.reporting.api.SeasonReporting;
import com.seasonplan.reporting.application.port.ComparisonPolicy;
import com.seasonplan.reporting.application.port.KpiPolicy;
import com.seasonplan.reporting.application.port.ReportSequencingPolicy;
import com.seasonplan.reporting.application.port.SeasonReportExporter;
import com.seasonplan.reporting.application.port.SeasonReportRepository;
import com.seasonplan.reporting.domain.ReportPolicy;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.NotFoundException;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Public production entry point; legacy numerical/sequence choices are not runtime defaults. */
public final class SeasonReportingService implements SeasonReporting {
  private final SeasonReportService owner;
  private final SeasonReportRepository reports;
  private final SeasonQueries seasons;
  private final CommandTransaction tx;
  private final AuditTrail audit;
  private final Clock clock;
  private final KpiPolicy kpi;
  private final ComparisonPolicy comparison;
  private final ReportSequencingPolicy sequencing;
  private final SeasonReportExporter exporter;

  /** Creates a season reporting service with its required collaborators. */
  public SeasonReportingService(
      SeasonReportService owner,
      SeasonReportRepository reports,
      SeasonQueries seasons,
      CommandTransaction tx,
      AuditTrail audit,
      Clock clock,
      KpiPolicy kpi,
      ComparisonPolicy comparison,
      ReportSequencingPolicy sequencing,
      SeasonReportExporter exporter) {
    this.owner = owner;
    this.reports = reports;
    this.seasons = seasons;
    this.tx = tx;
    this.audit = audit;
    this.clock = clock;
    this.kpi = kpi;
    this.comparison = comparison;
    this.sequencing = sequencing;
    this.exporter = exporter;
  }

  private void read(UUID plan, CurrentActor actor) {
    ReportAccess.require(actor, () -> seasons.get(plan).createdBy());
  }

  /** Generates the season report. */
  public SeasonReport generate(UUID plan, String title, CurrentActor actor) {
    return owner.generate(plan, title, actor, this::captureKpis);
  }

  private SeasonReport.KpiEvidence captureKpis(SeasonReport.Snapshot snapshot) {
    if (!snapshot.blockers().isEmpty()) {
      return null;
    }
    try {
      String version = kpi.version();
      return new SeasonReport.KpiEvidence(version, kpi.calculate(snapshot));
    } catch (com.seasonplan.reporting.api.ReportPolicyUnavailableException unavailable) {
      // Incomplete/unconfigured KPI evidence must not invent results or replace an existing report
      // snapshot.
      return null;
    }
  }

  /** Returns the present. */
  public SeasonReport present(UUID plan, Presentation command, CurrentActor actor) {
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.GENERATE_REPORT);
    return tx.execute(
        plan,
        () -> {
          var season = seasons.get(plan);
          ReportAccess.requireOwner(role, actor, season.createdBy());
          ReportPolicy.requireGenerationState(season.status());
          var source =
              reports.history(plan).stream()
                  .filter(r -> r.id().equals(command.sourceReportId()))
                  .max(Comparator.comparing(SeasonReport::status))
                  .orElseThrow(() -> new NotFoundException("report not found"));
          var draft =
              new SeasonReport(
                  UUID.randomUUID(),
                  plan,
                  reports.nextVersion(plan),
                  command.title(),
                  source.snapshot(),
                  source.blockers(),
                  SeasonReport.Status.DRAFT,
                  actor.username(),
                  clock.instant(),
                  null,
                  null,
                  source.kpiEvidence());
          reports.saveDraft(draft);
          audit.appendForObject(
              plan,
              draft.id().toString(),
              AuditAction.SEASON_REPORT_GENERATED,
              actor.username(),
              draft.id() + " presentation from " + source.id());
          return draft;
        });
  }

  /** Approves the season reporting. */
  public SeasonReport approve(UUID plan, UUID id, CurrentActor actor) {
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.APPROVE_REPORT);
    return tx.execute(
        plan,
        () -> {
          var draft =
              reports
                  .latestDraft(plan)
                  .orElseThrow(() -> new NotFoundException("draft report not found"));
          ReportPolicy.requireLatestDraft(id, draft);
          String version = sequencing.version();
          if (version == null || version.isBlank()) {
            throw new com.seasonplan.reporting.api.ReportPolicyUnavailableException();
          }
          sequencing.requireApproval(seasons.get(plan), draft, actor);
          return owner.approveAndComplete(plan, id, role, actor.username(), version);
        });
  }

  /** Archives the season reporting. */
  public SeasonFacts archive(UUID plan, CurrentActor actor) {
    return owner.archive(
        plan,
        LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.ARCHIVE_PLAN),
        actor.username());
  }

  /** Returns the history for season reporting. */
  public List<SeasonReport> history(UUID plan, CurrentActor actor) {
    read(plan, actor);
    return reports.history(plan);
  }

  /** Returns the version identifier for season reporting. */
  public SeasonReport version(UUID plan, int version, CurrentActor actor) {
    return history(plan, actor).stream()
        .filter(r -> r.version() == version)
        .max(Comparator.comparing(SeasonReport::status))
        .orElseThrow(() -> new NotFoundException("report version not found"));
  }

  /** Returns the comparison for season reporting. */
  public List<SeasonReport> comparison(UUID plan, CurrentActor actor) {
    read(plan, actor);
    comparison.version();
    return List.copyOf(
        comparison.select(
            owner.view(plan).orElseThrow(() -> new NotFoundException("report not found")),
            reports.approvedForSeasonType(seasons.get(plan).seasonType())));
  }

  /** Returns the KPIs. */
  public SeasonReport.Kpis kpis(UUID plan, int version, CurrentActor actor) {
    var report = version(plan, version, actor);
    if (report.kpiEvidence() == null) {
      throw new com.seasonplan.reporting.api.ReportPolicyUnavailableException();
    }
    return report.kpiEvidence().values();
  }

  /** Exports the season reporting in the requested format. */
  public Export export(UUID plan, int version, Format format, CurrentActor actor) {
    var report = version(plan, version, actor);
    ReportPolicy.requireApproved(Optional.of(report));
    String extension = format.name().toLowerCase(Locale.ROOT);
    return new Export(
        "season-" + plan + "-v" + version + "." + extension,
        format == Format.PDF ? "application/pdf" : "text/html; charset=UTF-8",
        exporter.render(report, extension));
  }
}
