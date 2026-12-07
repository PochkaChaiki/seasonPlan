package com.seasonplan.response.api;

import com.seasonplan.shared.application.QueryPage;

import java.util.UUID;

public interface ResponseHistoryQueries {
    QueryPage<ResponseCommands.Change> history(UUID planId, UUID incidentId, QueryPage.Request page);
}
