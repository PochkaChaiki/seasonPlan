package com.seasonplan.season.api;

import java.util.List;
import java.util.UUID;

/**
 * Read-only owner queries. Every result is a detached immutable snapshot of current persisted
 * state.
 */
public interface SeasonQueries {
  /** Returns the season facts by ID. */
  SeasonFacts get(UUID id);

  /** Lists the plans. */
  List<SeasonFacts> listPlans();

  /** Returns the material history. */
  List<com.seasonplan.season.domain.MaterialRevision> materialHistory(UUID id);
}
