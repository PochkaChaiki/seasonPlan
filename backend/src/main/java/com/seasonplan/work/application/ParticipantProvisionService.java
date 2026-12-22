package com.seasonplan.work.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.ExecutionTime;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProvisioning;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantProvisionPolicy;
import com.seasonplan.work.application.port.ParticipantProvisionRepository;
import com.seasonplan.work.domain.ParticipantRules;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Coordinates participant provision operations. */
public final class ParticipantProvisionService implements ParticipantProvisioning {
  private final ParticipantProvisionRepository repository;
  private final FairyAssignmentRepository assignments;
  private final CommandTransaction transactions;
  private final Clock clock;
  private final ParticipantProvisionPolicy policy;
  private final com.seasonplan.audit.api.AuditTrail audit;

  /** Creates a participant provision service with its required collaborators. */
  public ParticipantProvisionService(
      ParticipantProvisionRepository repository,
      CommandTransaction transactions,
      Clock clock,
      ParticipantProvisionPolicy policy,
      com.seasonplan.audit.api.AuditTrail audit,
      FairyAssignmentRepository assignments) {
    this.assignments = assignments;
    this.repository = repository;
    this.transactions = transactions;
    this.clock = clock;
    this.policy = policy;
    this.audit = audit;
  }

  @Override
  public QueryPage<EligibleAccount> eligibleAccounts(int limit, int offset, CurrentActor actor) {
    policy.require(actor);
    return repository.eligibleAccounts(new QueryPage.Request(limit, offset));
  }

  @Override
  public ParticipantFacts provision(ParticipantFacts facts, UUID accountId, CurrentActor actor) {
    policy.require(actor);
    ParticipantRules.requireValid(facts);
    policy.requireRegistrationFacts(facts, accountId);
    return transactions.create(
        () -> {
          assignments.lockParticipants(List.of(facts.id()));
          repository.insert(
              facts,
              accountId,
              actor.userId().toString(),
              ExecutionTime.canonical(clock.instant()),
              policy.version());
          audit.appendForObject(
              null,
              facts.id(),
              com.seasonplan.audit.api.AuditAction.WORK_PARTICIPANT_PROVISIONED,
              actor.userId().toString(),
              facts.id());
          return facts;
        });
  }
}
