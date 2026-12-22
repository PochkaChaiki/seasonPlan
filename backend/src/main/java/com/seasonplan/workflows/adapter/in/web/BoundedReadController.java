package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.monitoring.api.MetricHistoryQueries;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.reporting.api.ReportHistoryQueries;
import com.seasonplan.response.api.IncidentQueries;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.api.ResponseHistoryQueries;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.season.domain.MaterialRevision;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.application.LegacyExecutionMetadataException;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkTaskQueries;
import com.seasonplan.work.domain.MagicTaskStatus;
import com.seasonplan.workflows.application.SeasonDashboard;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for bounded read. */
@RestController
@PreAuthorize("isAuthenticated()")
@RequestMapping("/season-plans")
public class BoundedReadController {
  private final CurrentActorProvider actors;
  private final UserReferenceQueries users;
  private final SeasonBrowseQueries seasons;
  private final WorkTaskQueries tasks;
  private final IncidentQueries incidents;
  private final MetricHistoryQueries metrics;
  private final ResponseHistoryQueries responseHistory;
  private final ReportHistoryQueries reports;
  private final SeasonDashboard dashboard;

  /** Creates a bounded read controller with its required collaborators. */
  public BoundedReadController(
      CurrentActorProvider actors,
      UserReferenceQueries users,
      SeasonBrowseQueries seasons,
      WorkTaskQueries tasks,
      IncidentQueries incidents,
      MetricHistoryQueries metrics,
      ResponseHistoryQueries responseHistory,
      ReportHistoryQueries reports,
      SeasonDashboard dashboard) {
    this.actors = actors;
    this.users = users;
    this.seasons = seasons;
    this.tasks = tasks;
    this.incidents = incidents;
    this.metrics = metrics;
    this.responseHistory = responseHistory;
    this.reports = reports;
    this.dashboard = dashboard;
  }

  /** Searches for the season browse queries matching the supplied criteria. */
  @GetMapping("/search")
  public QueryPage<SeasonBrowseQueries.Summary> search(
      @RequestParam(required = false) SeasonPlanStatus status,
      @RequestParam(required = false) String territory,
      @RequestParam(required = false) String user,
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    return seasons.search(
        new SeasonBrowseQueries.Filter(status, territory, user, q),
        activeActor(),
        new QueryPage.Request(limit, offset));
  }

  /** Returns the material. */
  @GetMapping("/{id}/material-history/page")
  public QueryPage<MaterialRevision> material(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    return seasons.materialHistory(id, activeActor(), new QueryPage.Request(limit, offset));
  }

  /** Returns the tasks. */
  @GetMapping("/{id}/tasks/page")
  public QueryPage<TaskFacts> tasks(
      @PathVariable UUID id,
      @RequestParam(required = false) MagicTaskStatus status,
      @RequestParam(required = false) String talent,
      @RequestParam(required = false) String assignee,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    var page = new QueryPage.Request(limit, offset);
    try {
      requirePlan(id, PlanReadPolicy.Capability.TASKS);
    } catch (AccessDeniedForRoleException denied) {
      return tasks.participantPage(id, status, talent, assignee, page, activeActor());
    }
    return tasks.page(id, status, talent, assignee, page);
  }

  /** Returns the incidents. */
  @GetMapping("/{id}/incidents/page")
  public QueryPage<MagicIncident> incidents(
      @PathVariable UUID id,
      @RequestParam(required = false) MagicIncident.Severity severity,
      @RequestParam(required = false) MagicIncident.Status status,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    requirePlan(id, PlanReadPolicy.Capability.RESPONSE);
    return incidents.search(id, severity, status, new QueryPage.Request(limit, offset));
  }

  /** Returns the responses. */
  @GetMapping("/{id}/response-history/page")
  public QueryPage<ResponseCommands.Change> responses(
      @PathVariable UUID id,
      @RequestParam(required = false) UUID incidentId,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    requirePlan(id, PlanReadPolicy.Capability.RESPONSE);
    return responseHistory.history(id, incidentId, new QueryPage.Request(limit, offset));
  }

  /** Returns the measurements. */
  @GetMapping("/{id}/measurements/page")
  public QueryPage<MetricHistoryQueries.Item> measurements(
      @PathVariable UUID id,
      @RequestParam(required = false) String metric,
      @RequestParam(required = false) String territory,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    requirePlan(id, PlanReadPolicy.Capability.MEASUREMENTS);
    return metrics.history(
        id,
        new MetricHistoryQueries.Filter(metricDefinition(metric), territory, from, to),
        new QueryPage.Request(limit, offset));
  }

  /** Returns the reports. */
  @GetMapping("/{id}/reports/page")
  public QueryPage<ReportHistoryQueries.Entry> reports(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    return reports.historyPage(id, activeActor(), new QueryPage.Request(limit, offset));
  }

  /** Returns the dashboard. */
  @GetMapping("/{id}/dashboard")
  public SeasonDashboard.Snapshot dashboard(
      @PathVariable UUID id,
      @RequestParam(defaultValue = "20") int limit,
      @RequestParam(defaultValue = "0") int incidentOffset,
      @RequestParam(defaultValue = "0") int taskOffset) {
    requirePlan(id);
    return dashboard.get(
        id, new QueryPage.Request(limit, incidentOffset), new QueryPage.Request(limit, taskOffset));
  }

  /** Returns the legacy metadata. */
  @ExceptionHandler(LegacyExecutionMetadataException.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  public Map<String, String> legacyMetadata() {
    return Map.of("code", "LEGACY_EXECUTION_METADATA_REQUIRED");
  }

  private void requirePlan(UUID id, PlanReadPolicy.Capability capability) {
    var actor = activeActor();
    var plan = seasons.getSummary(id);
    PlanReadPolicy.require(actor, plan.createdBy(), plan.status(), capability);
  }

  private void requirePlan(UUID id) {
    var actor = activeActor();
    LifecycleAccessPolicy.planReadCreator(actor);
    LifecycleAccessPolicy.requireReviewHistory(actor, seasons.getSummary(id).createdBy());
  }

  private CurrentActor activeActor() {
    var actor = actors.currentActor();
    if (users.findActiveUser(actor.userId()).isEmpty()) {
      throw new AccessDeniedException("active account is required");
    }
    return actor;
  }

  private MetricDefinition metricDefinition(String key) {
    if (key == null) {
      return null;
    }
    try {
      return MetricDefinition.forKey(key);
    } catch (IllegalArgumentException unknown) {
      throw QueryPage.invalid("metric", "unknown metric key");
    }
  }
}
