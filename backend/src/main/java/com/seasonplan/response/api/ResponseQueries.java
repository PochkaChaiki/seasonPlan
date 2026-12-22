package com.seasonplan.response.api;

import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import java.util.List;
import java.util.UUID;

/**
 * Frozen lists of supported immutable incident/action records. Domain guards remain authoritative.
 */
public interface ResponseQueries {
  /** Returns the incidents for plan. */
  List<MagicIncident> incidentsForPlan(UUID planId);

  /** Returns the corrections for plan. */
  List<CorrectionAction> correctionsForPlan(UUID planId);
}
