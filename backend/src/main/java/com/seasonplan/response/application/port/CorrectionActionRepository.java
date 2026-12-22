package com.seasonplan.response.application.port;

import com.seasonplan.response.domain.CorrectionAction;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for correction action records. */
public interface CorrectionActionRepository {
  /** Finds the correction action by ID. */
  Optional<CorrectionAction> find(UUID id);

  /** Returns the by key. */
  Optional<CorrectionAction> byKey(String key);

  /** Resolves the correction action for the supplied plan. */
  List<CorrectionAction> forPlan(UUID planId);

  /** Returns the all open. */
  List<CorrectionAction> allOpen();

  /** The deduplicationKey is unique. */
  void save(CorrectionAction action);
}
