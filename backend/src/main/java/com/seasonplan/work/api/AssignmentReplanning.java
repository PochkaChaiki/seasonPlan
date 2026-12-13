package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;

public interface AssignmentReplanning {
  ReplacementFacts replace(ReplacementRequest request, CurrentActor actor);
}
