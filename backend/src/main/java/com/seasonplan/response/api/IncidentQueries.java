package com.seasonplan.response.api;

import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.shared.application.QueryPage;
import java.util.UUID;

/** Read operations for incident. */
public interface IncidentQueries {
  /** Searches for the magic incident by plan ID. */
  QueryPage<MagicIncident> search(
      UUID planId,
      MagicIncident.Severity severity,
      MagicIncident.Status status,
      QueryPage.Request page);

  /** Returns the active incident. */
  QueryPage<MagicIncident> active(UUID planId, QueryPage.Request page);

  /** Reports whether the incident has a critical incident. */
  boolean hasCriticalIncident(UUID planId);
}
