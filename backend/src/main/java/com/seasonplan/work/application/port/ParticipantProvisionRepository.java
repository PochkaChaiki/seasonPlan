package com.seasonplan.work.application.port;

import com.seasonplan.work.api.ParticipantFacts;
import java.time.Instant;
import java.util.UUID;

public interface ParticipantProvisionRepository {
  void insert(
      ParticipantFacts facts, UUID accountId, String actorId, Instant time, String policyVersion);
}
