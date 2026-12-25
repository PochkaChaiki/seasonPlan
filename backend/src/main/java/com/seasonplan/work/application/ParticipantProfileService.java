package com.seasonplan.work.application;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProfileConflictException;
import com.seasonplan.work.api.ParticipantProfileConflictException.Kind;
import com.seasonplan.work.api.ParticipantProfiles;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.ParticipantProfileRepository;
import com.seasonplan.work.application.port.ParticipantProfileRepository.LinkedProfile;
import com.seasonplan.work.application.port.ParticipantProvisionPolicy;
import com.seasonplan.work.domain.ParticipantRules;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Changes participant facts without changing identity, provisioning or assigned work. */
public final class ParticipantProfileService implements ParticipantProfiles {
  private final ParticipantProfileRepository profiles;
  private final ParticipantAccountLink accounts;
  private final FairyAssignmentRepository assignments;
  private final ParticipantProvisionPolicy policy;
  private final CommandTransaction transactions;

  /** Creates the linked participant profile service. */
  public ParticipantProfileService(
      ParticipantProfileRepository profiles,
      ParticipantAccountLink accounts,
      FairyAssignmentRepository assignments,
      ParticipantProvisionPolicy policy,
      CommandTransaction transactions) {
    this.profiles = profiles;
    this.accounts = accounts;
    this.assignments = assignments;
    this.policy = policy;
    this.transactions = transactions;
  }

  @Override
  public List<DirectoryEntry> listEditable(int limit, int offset, CurrentActor actor) {
    requireRole(actor, ActorRole.TALENT_COORDINATOR);
    policy.require(actor);
    if (limit < 1 || limit > 100 || offset < 0 || offset > 100_000) {
      throw new DomainValidationException(
          Map.of("page", List.of("limit must be 1..100 and offset must be 0..100000")));
    }
    return profiles.listLinked(limit, offset);
  }

  @Override
  public Snapshot get(String participantId, CurrentActor actor) {
    requireRole(actor, ActorRole.TALENT_COORDINATOR);
    return profile(participantId).snapshot();
  }

  @Override
  public Snapshot getOwn(CurrentActor actor) {
    requireRole(actor, ActorRole.FAIRY_PARTICIPANT);
    return ownProfile(actor).snapshot();
  }

  @Override
  public Snapshot update(
      String participantId,
      UUID version,
      String displayName,
      Set<String> talents,
      List<TimeWindow> availability,
      CurrentActor actor) {
    requireRole(actor, ActorRole.TALENT_COORDINATOR);
    policy.require(actor);
    return transactions.create(
        () -> {
          lockEdit(participantId, actor);
          var current = profile(participantId);
          requireVersion(current.snapshot(), version);
          var proposed = new ParticipantFacts(participantId, displayName, talents, availability);
          ParticipantRules.requireValidProfile(proposed);
          policy.requireRegistrationFacts(proposed, current.accountId());
          requirePreservedWork(proposed);
          if (!profiles.update(proposed, version, actor.userId())) {
            throw stale();
          }
          return profile(participantId).snapshot();
        });
  }

  @Override
  public Snapshot updateOwnTalents(UUID version, Set<String> talents, CurrentActor actor) {
    requireRole(actor, ActorRole.FAIRY_PARTICIPANT);
    policy.requireSelfTalentEdit(actor);
    return transactions.create(
        () -> {
          String participantId =
              accounts
                  .participantForAccount(actor.userId())
                  .orElseThrow(ParticipantProfileService::notFound);
          lockEdit(participantId, actor);
          var current = ownProfile(actor).snapshot();
          requireVersion(current, version);
          ParticipantRules.requireEditableTalents(talents);
          var facts = current.facts();
          var proposed =
              new ParticipantFacts(facts.id(), facts.displayName(), talents, facts.availability());
          requirePreservedWork(proposed);
          if (!profiles.updateTalents(participantId, proposed.talents(), version, actor.userId())) {
            throw stale();
          }
          return ownProfile(actor).snapshot();
        });
  }

  private LinkedProfile profile(String participantId) {
    return profiles
        .findByParticipant(participantId)
        .orElseThrow(ParticipantProfileService::notFound);
  }

  private LinkedProfile ownProfile(CurrentActor actor) {
    return profiles.findByAccount(actor.userId()).orElseThrow(ParticipantProfileService::notFound);
  }

  private void lockEdit(String participantId, CurrentActor actor) {
    // Take the assignment lock first. Do not acquire season locks inside this command.
    assignments.lockParticipants(List.of(participantId));
    if (!profiles.lockActiveActor(actor.userId())) {
      throw new AccessDeniedForRoleException("active account required");
    }
  }

  private void requirePreservedWork(ParticipantFacts proposed) {
    for (var requirement : profiles.unresolvedWork(proposed.id())) {
      try {
        ParticipantRules.requireAvailable(proposed, requirement.talent(), requirement.window());
      } catch (DomainValidationException invalid) {
        throw new ParticipantProfileConflictException(
            Kind.ASSIGNMENT, "Keep the talents and availability required by current assignments.");
      }
    }
  }

  private static void requireRole(CurrentActor actor, ActorRole role) {
    if (!actor.roles().contains(role)) {
      throw new AccessDeniedForRoleException(role);
    }
  }

  private static void requireVersion(Snapshot current, UUID expected) {
    if (!current.version().equals(expected)) {
      throw stale();
    }
  }

  private static ParticipantProfileConflictException stale() {
    return new ParticipantProfileConflictException(
        Kind.STALE, "Reload the participant profile and retry with its current ETag.");
  }

  private static NotFoundException notFound() {
    return new NotFoundException("Linked participant profile not found");
  }
}
