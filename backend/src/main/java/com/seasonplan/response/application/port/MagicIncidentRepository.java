package com.seasonplan.response.application.port;

import com.seasonplan.response.domain.MagicIncident;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for magic incident records. */
public interface MagicIncidentRepository {
  /** Finds the magic incident by ID. */
  Optional<MagicIncident> find(UUID id);

  /** Resolves the magic incident for the supplied plan. */
  List<MagicIncident> forPlan(UUID planId);

  /** Saves the incident. */
  void save(MagicIncident incident);
}
