package com.seasonplan.response.api;

import com.seasonplan.shared.application.QueryPage;
import java.util.UUID;

/** Read operations for response history. */
public interface ResponseHistoryQueries {
  /** Returns the history for response. */
  QueryPage<ResponseCommands.Change> history(UUID planId, UUID incidentId, QueryPage.Request page);
}
