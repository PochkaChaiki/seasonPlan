package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import java.util.UUID;

public interface ParticipantProvisioning {
  ParticipantFacts provision(ParticipantFacts facts, UUID accountId, CurrentActor actor);
}
