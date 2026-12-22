package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import java.util.UUID;

/** Self-confirmation using a trusted authenticated actor and provisioned account linkage. */
public interface AssignmentParticipation {
  /** Confirms the assignment participation. */
  AssignmentFacts confirm(UUID taskId, UUID assignmentId, CurrentActor actor);
}
