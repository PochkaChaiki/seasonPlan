package com.seasonplan.work.application.port;

import com.seasonplan.identity.api.CurrentActor;

/** Owner authority for replacement. No production authorization matrix has been approved. */
public interface AssignmentReplacementPolicy {
  /** Returns the version identifier for assignment replacement. */
  String version();

  /** Checks the actor before allowing the operation. */
  void require(CurrentActor actor);
}
