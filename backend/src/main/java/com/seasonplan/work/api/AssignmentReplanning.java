package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;

/** Capability boundary for assignment replanning. */
public interface AssignmentReplanning {
  /** Replaces the assignment replanning. */
  ReplacementFacts replace(ReplacementRequest request, CurrentActor actor);
}
