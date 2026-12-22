package com.seasonplan.reporting.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.api.ReportHistoryQueries;
import com.seasonplan.reporting.application.port.ReportHistoryRepository;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.shared.application.QueryPage;
import java.util.UUID;

/** Coordinates report history operations. */
public final class ReportHistoryService implements ReportHistoryQueries {
  private final SeasonBrowseQueries seasons;
  private final ReportHistoryRepository reports;

  /** Creates a report history service from the supplied seasons and reports. */
  public ReportHistoryService(SeasonBrowseQueries seasons, ReportHistoryRepository reports) {
    this.seasons = seasons;
    this.reports = reports;
  }

  @Override
  public QueryPage<Entry> historyPage(UUID planId, CurrentActor actor, QueryPage.Request page) {
    ReportAccess.require(actor, () -> seasons.getSummary(planId).createdBy());
    return reports.historyPage(planId, page);
  }
}
