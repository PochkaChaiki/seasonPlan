package com.seasonplan.season.api;

import com.seasonplan.identity.api.CurrentActor;
import java.util.UUID;

/** Permanently removes an owned draft from operational use without removing its evidence. */
public interface SeasonDraftDeletion {
  /** Logical deletion requires the version of the plan that the actor inspected. */
  void delete(UUID planId, UUID expectedVersion, CurrentActor actor);
}
