package com.seasonplan.work.application;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.application.port.ParticipantProvisionPolicy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Allows coordinators to provision linked participants in the educational environment. */
public final class EducationalParticipantProvisionPolicy implements ParticipantProvisionPolicy {
  @Override
  public String version() {
    return "EDUCATIONAL_PARTICIPANT_PROVISION_V1";
  }

  @Override
  public void require(CurrentActor actor) {
    if (!actor.roles().contains(ActorRole.TALENT_COORDINATOR)) {
      throw new AccessDeniedForRoleException("talent coordinator is required");
    }
  }

  @Override
  public void requireSelfTalentEdit(CurrentActor actor) {
    if (!actor.roles().contains(ActorRole.FAIRY_PARTICIPANT)) {
      throw new AccessDeniedForRoleException("fairy participant is required");
    }
  }

  @Override
  public void requireRegistrationFacts(ParticipantFacts facts, UUID accountId) {
    if (accountId == null) {
      throw new DomainValidationException(Map.of("accountId", List.of("account is required")));
    }
    if (facts.talents().isEmpty() || facts.availability().isEmpty()) {
      throw new DomainValidationException(
          Map.of(
              "participant", List.of("at least one talent and availability window are required")));
    }
  }
}
