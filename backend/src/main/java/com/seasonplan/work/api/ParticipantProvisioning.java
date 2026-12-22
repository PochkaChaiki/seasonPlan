package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.shared.application.QueryPage;
import java.util.UUID;

/** Capability boundary for participant provisioning. */
public interface ParticipantProvisioning {
  /** Identity fields needed for registration, not an administrative account record. */
  record EligibleAccount(UUID id, String displayName) {}

  /** Lists enabled and unbound participant accounts for an authorized actor. */
  QueryPage<EligibleAccount> eligibleAccounts(int limit, int offset, CurrentActor actor);

  /** Provisions the participant facts and account link. */
  ParticipantFacts provision(ParticipantFacts facts, UUID accountId, CurrentActor actor);
}
