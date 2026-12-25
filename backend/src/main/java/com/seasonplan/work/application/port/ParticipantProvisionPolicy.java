package com.seasonplan.work.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.WorkPolicyUnavailableException;
import java.util.UUID;

/** Decision rules for participant provision. */
public interface ParticipantProvisionPolicy {
  /** Returns the version identifier for participant provision. */
  String version();

  /** Checks the actor before allowing the operation. */
  void require(CurrentActor actor);

  /** Allows self talent edits only when explicitly supported by the configured policy. */
  default void requireSelfTalentEdit(CurrentActor actor) {
    throw new WorkPolicyUnavailableException("participant-provision");
  }

  /** Checks any additional requirements for new registrations. */
  default void requireRegistrationFacts(ParticipantFacts facts, UUID accountId) {}
}
