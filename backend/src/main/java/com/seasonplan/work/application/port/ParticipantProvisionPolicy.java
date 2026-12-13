package com.seasonplan.work.application.port;

import com.seasonplan.identity.api.CurrentActor;

public interface ParticipantProvisionPolicy {
  String version();

  void require(CurrentActor actor);
}
