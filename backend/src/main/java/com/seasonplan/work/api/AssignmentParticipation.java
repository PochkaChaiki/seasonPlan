package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import java.util.UUID;

/** Self-confirmation using a trusted authenticated actor and provisioned account linkage. */
public interface AssignmentParticipation {
  /** Confirms the assignment participation. */
  AssignmentFacts confirm(UUID taskId, UUID assignmentId, CurrentActor actor);

  /** The caller's assignment was replaced and no longer permits confirmation. */
  final class Superseded extends RuntimeException {
    /** Creates the conflict for a replaced assignment. */
    public Superseded() {
      super("This assignment has been replaced.");
    }
  }
}
