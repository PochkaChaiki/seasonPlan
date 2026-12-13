package com.seasonplan.work.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.application.port.AssignmentReplacementPolicy;
import java.util.*;

public final class UnavailableAssignmentReplacementPolicy implements AssignmentReplacementPolicy {
  public String version() {
    return "UNAVAILABLE";
  }

  public void require(CurrentActor actor) {
    throw new com.seasonplan.work.api.WorkPolicyUnavailableException("assignment-replacement");
  }
}
