package com.seasonplan.reporting.application.port;

import com.seasonplan.reporting.api.ReportHistoryQueries.Entry;
import com.seasonplan.shared.application.QueryPage;
import java.util.UUID;

/** Persistence operations for report history records. */
public interface ReportHistoryRepository {
  /** Returns the history page. */
  QueryPage<Entry> historyPage(UUID planId, QueryPage.Request page);
}
