package com.seasonplan.response.api;

import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.shared.application.QueryPage;
import java.util.UUID;

public interface IncidentQueries {
  QueryPage<MagicIncident> search(
      UUID planId,
      MagicIncident.Severity severity,
      MagicIncident.Status status,
      QueryPage.Request page);

  QueryPage<MagicIncident> active(UUID planId, QueryPage.Request page);

  boolean hasCriticalIncident(UUID planId);
}
