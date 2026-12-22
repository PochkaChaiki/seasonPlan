package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.api.PollenResources.HistoricalUsage;
import java.util.List;

/** Return only immutable, actually approved archived usage facts. No synthesized legacy values. */
@FunctionalInterface
public interface PollenDemandHistory {
  /** Returns the archived usage. */
  List<HistoricalUsage> archivedUsage();
}
