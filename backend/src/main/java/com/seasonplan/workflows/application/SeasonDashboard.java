package com.seasonplan.workflows.application;

import com.seasonplan.monitoring.api.MetricHistoryQueries;
import com.seasonplan.pollen.api.LocalPollenQueries;
import com.seasonplan.response.api.IncidentQueries;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkTaskQueries;
import java.util.List;
import java.util.UUID;

/** Capability boundary for season dashboard. */
public interface SeasonDashboard {
  /** Point-in-time snapshot of season dashboard. */
  record Snapshot(
      SeasonBrowseQueries.Summary season,
      LocalPollenQueries.Snapshot pollen,
      boolean hasCriticalIncident,
      QueryPage<MagicIncident> activeIncidents,
      QueryPage<TaskFacts> overdueTasks,
      List<MetricHistoryQueries.Item> latestMetrics) {
    public Snapshot {
      latestMetrics = List.copyOf(latestMetrics);
    }
  }

  /** Returns the snapshot by plan ID. */
  Snapshot get(UUID planId, QueryPage.Request incidentPage, QueryPage.Request taskPage);

  /** Returns the compose. */
  static SeasonDashboard compose(
      SeasonBrowseQueries seasons,
      LocalPollenQueries pollen,
      IncidentQueries incidents,
      WorkTaskQueries tasks,
      MetricHistoryQueries metrics) {
    return (id, incidentPage, taskPage) -> {
      var season = seasons.getSummary(id);
      var resources = pollen.localSnapshot(id, season.materialRevision());
      return new Snapshot(
          season,
          resources,
          incidents.hasCriticalIncident(id),
          incidents.active(id, incidentPage),
          tasks.overdue(id, resources.asOf(), taskPage),
          metrics.latestByMetric(id));
    };
  }
}
