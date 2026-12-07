package com.seasonplan.work.application.port;
import com.seasonplan.identity.api.CurrentActor;
/** Owner authority for replacement. No production authorization matrix has been approved. */
public interface AssignmentReplacementPolicy {
    String version();
    void require(CurrentActor actor);
}
