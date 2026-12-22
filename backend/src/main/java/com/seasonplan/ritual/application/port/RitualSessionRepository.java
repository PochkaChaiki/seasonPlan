package com.seasonplan.ritual.application.port;

import com.seasonplan.ritual.domain.RitualSession;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for ritual session records. */
public interface RitualSessionRepository {
  /** Finds the ritual session by ID. */
  Optional<RitualSession> find(UUID id);

  /** Resolves the ritual session for the supplied plan. */
  List<RitualSession> forPlan(UUID planId);

  /** Saves the session. */
  void save(RitualSession session);
}
