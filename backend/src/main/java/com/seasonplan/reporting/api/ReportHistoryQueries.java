package com.seasonplan.reporting.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.shared.application.QueryPage;

import java.util.UUID;

public interface ReportHistoryQueries {
    /** The full snapshot is available separately by report version. */
    record Entry(UUID id, int version, String title, SeasonReport.Status status) { }

    QueryPage<Entry> historyPage(UUID planId, CurrentActor actor, QueryPage.Request page);
}
