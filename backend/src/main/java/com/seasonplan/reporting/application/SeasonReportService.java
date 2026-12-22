package com.seasonplan.reporting.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.monitoring.api.MetricQueries;
import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.reporting.api.CatalogVersionProvider;
import com.seasonplan.reporting.api.RequiredTaskResults;
import com.seasonplan.reporting.application.port.SeasonReportExporter;
import com.seasonplan.reporting.application.port.SeasonReportRepository;
import com.seasonplan.reporting.domain.ReportPolicy;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.response.api.ResponseQueries;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.ritual.api.RitualQueries;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonLifecycle;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.NotFoundException;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Report snapshots, approval with atomic plan completion, approved-snapshot export and archival.
 */
public class SeasonReportService {
  /** Supported values for format. */
  public enum Format {
    HTML,
    PDF
  }

  /** Export for season report service. */
  public record Export(String filename, String contentType, byte[] content) {
    /** Initializes the export and validates its inputs. */
    public Export {
      content = content.clone();
    }

    @Override
    public byte[] content() {
      return content.clone();
    }
  }

  private final SeasonQueries seasons;
  private final SeasonLifecycle lifecycle;
  private final RequiredTaskResults tasks;
  private final RitualQueries rituals;
  private final MetricQueries metrics;
  private final ResponseQueries response;
  private final PollenOperations pollen;
  private final SeasonReportRepository reports;
  private final CatalogVersionProvider catalog;
  private final SeasonReportExporter exporter;
  private final CommandTransaction transactions;
  private final AuditTrail audit;
  private final Clock clock;

  /** Creates a season report service with its required collaborators. */
  public SeasonReportService(
      SeasonQueries seasons,
      SeasonLifecycle lifecycle,
      RequiredTaskResults tasks,
      RitualQueries rituals,
      MetricQueries metrics,
      ResponseQueries response,
      PollenOperations pollen,
      SeasonReportRepository reports,
      CatalogVersionProvider catalog,
      SeasonReportExporter exporter,
      CommandTransaction transactions,
      AuditTrail audit,
      Clock clock) {
    this.seasons = seasons;
    this.lifecycle = lifecycle;
    this.tasks = tasks;
    this.rituals = rituals;
    this.metrics = metrics;
    this.response = response;
    this.pollen = pollen;
    this.reports = reports;
    this.catalog = catalog;
    this.exporter = exporter;
    this.transactions = transactions;
    this.audit = audit;
    this.clock = clock;
  }

  /** Generates the season report. */
  public SeasonReport generate(UUID planId, String title, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.GENERATE_REPORT);
    return generate(
        planId,
        title,
        actorId,
        plan -> LifecycleAccessPolicy.requireReportOwner(role, actorId, plan.createdBy()),
        snapshot -> null);
  }

  SeasonReport generate(
      UUID planId,
      String title,
      CurrentActor actor,
      java.util.function.Function<SeasonReport.Snapshot, SeasonReport.KpiEvidence> kpis) {
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.GENERATE_REPORT);
    return generate(
        planId,
        title,
        actor.username(),
        plan -> ReportAccess.requireOwner(role, actor, plan.createdBy()),
        kpis);
  }

  private SeasonReport generate(
      UUID planId,
      String title,
      String actorId,
      Consumer<SeasonFacts> requireOwner,
      java.util.function.Function<SeasonReport.Snapshot, SeasonReport.KpiEvidence> kpis) {
    return transactions.execute(
        planId,
        () -> {
          SeasonFacts plan = seasons.get(planId);
          requireOwner.accept(plan);
          ReportPolicy.requireGenerationState(plan.status());
          SeasonReport.Snapshot snapshot = snapshot(plan);
          SeasonReport report =
              new SeasonReport(
                  UUID.randomUUID(),
                  planId,
                  reports.nextVersion(planId),
                  title,
                  snapshot,
                  snapshot.blockers(),
                  SeasonReport.Status.DRAFT,
                  actorId,
                  clock.instant(),
                  null,
                  null,
                  kpis.apply(snapshot));
          reports.saveDraft(report);
          audit.appendForObject(
              planId,
              report.id().toString(),
              AuditAction.SEASON_REPORT_GENERATED,
              actorId,
              report.id().toString());
          return report;
        });
  }

  /** Approves the report and completes the season when required, in one transaction. */
  public SeasonReport approveAndComplete(
      UUID planId, UUID reportId, ActorRole role, String actorId) {
    return approveAndComplete(planId, reportId, role, actorId, "educational-legacy-sequence-v1");
  }

  /** Approves the report and completes the season when required, in one transaction. */
  public SeasonReport approveAndComplete(
      UUID planId, UUID reportId, ActorRole role, String actorId, String policyVersion) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.APPROVE_REPORT);
    return transactions.execute(
        planId,
        () -> {
          SeasonFacts plan = seasons.get(planId);
          ReportPolicy.requireApprovalState(plan.status());
          SeasonReport draft =
              reports
                  .latestDraft(planId)
                  .orElseThrow(() -> new NotFoundException("draft report not found"));
          ReportPolicy.requireLatestDraft(reportId, draft);
          SeasonReport.Snapshot current = snapshot(plan);
          ReportPolicy.requireApprovableSnapshot(current, draft);
          SeasonReport approved = draft.approve(actorId, clock.instant());
          boolean completing = ReportPolicy.requiresCompletion(plan.status());
          reports.appendApproved(approved);
          audit.appendForObject(
              planId,
              approved.id().toString(),
              AuditAction.SEASON_REPORT_APPROVED,
              actorId,
              approved.id() + " sequence=" + policyVersion);
          if (completing) {
            lifecycle.complete(planId, evidence(approved), actorId);
          }
          return approved;
        });
  }

  /** Archives the completed season using its latest approved report as evidence. */
  public SeasonFacts archive(UUID planId, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.ARCHIVE_PLAN);
    return transactions.execute(
        planId,
        () -> {
          SeasonFacts plan = seasons.get(planId);
          ReportPolicy.requireArchiveState(plan.status());
          ReportPolicy.requireNoCriticalForArchive(response.incidentsForPlan(planId));
          SeasonReport approved = approved(planId);
          ReportPolicy.requireLatestApprovedRevision(approved, reports.latestDraft(planId));
          lifecycle.archive(planId, evidence(approved), actorId);
          return seasons.get(planId);
        });
  }

  /** Returns the current draft or approved report for a plan. */
  public Optional<SeasonReport> view(UUID planId) {
    seasons.get(planId);
    Optional<SeasonReport> approved = reports.latestApproved(planId);
    Optional<SeasonReport> draft = reports.latestDraft(planId);
    return ReportPolicy.selectCurrent(draft, approved);
  }

  /** Exports the season report in the requested format. */
  public Export export(UUID planId, Format format) {
    seasons.get(planId);
    SeasonReport report = approved(planId);
    String extension = format.name().toLowerCase(Locale.ROOT);
    return new Export(
        "season-" + planId + "-v" + report.version() + "." + extension,
        format == Format.PDF ? "application/pdf" : "text/html; charset=UTF-8",
        exporter.render(report, extension));
  }

  /** Returns the historical comparison. */
  public List<SeasonReport> historicalComparison(UUID planId) {
    SeasonFacts plan = seasons.get(planId);
    int year = clock.instant().atZone(ZoneOffset.UTC).getYear();
    String version = catalog.forPlan(planId);
    return ReportPolicy.historical(reports.approvedForSeasonType(plan.seasonType()), version, year);
  }

  private SeasonLifecycle.ReportEvidence evidence(SeasonReport report) {
    return new SeasonLifecycle.ReportEvidence(
        report.id(),
        report.seasonPlanId(),
        report.status() == SeasonReport.Status.APPROVED,
        report.snapshot().incidents().stream().anyMatch(MagicIncident::critical));
  }

  private SeasonReport approved(UUID planId) {
    return ReportPolicy.requireApproved(reports.latestApproved(planId));
  }

  private SeasonReport.Snapshot snapshot(SeasonFacts plan) {
    UUID id = plan.id();
    return ReportPolicy.snapshot(
        plan,
        catalog.forPlan(id),
        tasks.requiredResults(id),
        metrics.forPlan(id),
        response.incidentsForPlan(id),
        response.correctionsForPlan(id),
        rituals.forPlan(id),
        pollen.usage(id).orElse(null));
  }
}
