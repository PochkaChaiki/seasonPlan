package com.seasonplan.reporting.application.port;

import com.seasonplan.reporting.api.ReportHistoryQueries.Entry;
import com.seasonplan.shared.application.QueryPage;

import java.util.UUID;

public interface ReportHistoryRepository {
    QueryPage<Entry> historyPage(UUID planId, QueryPage.Request page);
}
