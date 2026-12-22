package com.seasonplan.ritual.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.ritual.api.RitualCommands;
import com.seasonplan.ritual.api.RitualPolicyUnavailableException;
import com.seasonplan.ritual.application.port.RitualAuthority;
import com.seasonplan.ritual.application.port.RitualStartRepository;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/** Coordinates ritual command operations. */
public final class RitualCommandService implements RitualCommands {
  private final RitualService engine;
  private final RitualStartRepository starts;
  private final SeasonQueries seasons;
  private final CommandTransaction transactions;
  private final RitualAuthority authority;
  private final SeasonApprovalEvidence approvals;

  /** Creates a ritual command service with its required collaborators. */
  public RitualCommandService(
      RitualService engine,
      RitualStartRepository starts,
      SeasonQueries seasons,
      CommandTransaction transactions,
      RitualAuthority authority,
      SeasonApprovalEvidence approvals) {
    this.engine = engine;
    this.starts = starts;
    this.seasons = seasons;
    this.transactions = transactions;
    this.authority = authority;
    this.approvals = approvals;
  }

  /** Records an event in the authorized ritual attempt. */
  public com.seasonplan.ritual.domain.RitualSession event(
      ProtocolEvent request, CurrentActor actor) {
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.RECORD_RITUAL_EVENT);
    return engine.recordEvent(
        request.sessionId(), request.type(), request.payload(), role, actor.userId().toString());
  }

  /** Finishes the ritual command. */
  public com.seasonplan.ritual.domain.RitualSession finish(Finish request, CurrentActor actor) {
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.FINISH_RITUAL);
    com.seasonplan.ritual.domain.RitualPolicy.validateFailure(
        request.failureCode(), request.failureMessage());
    return engine.finishAuthorized(
        request.sessionId(),
        request.failureCode(),
        request.failureMessage(),
        role,
        actor.userId().toString(),
        (plan, session) -> {
          if (request.failureCode() != null) {
            return "DIAGNOSTIC_FAILURE_V1";
          }
          if (!starts.hasChiefSanction(session.id())) {
            throw new RitualPolicyUnavailableException();
          }
          var launch =
              starts.forSession(session.id()).orElseThrow(RitualPolicyUnavailableException::new);
          com.seasonplan.ritual.domain.RitualLaunchRules.requireCurrent(plan, session, launch);
          return authority.requireSuccessfulCompletion(plan, session, launch, actor);
        });
  }

  /** Starts the ritual command. */
  public Started start(Start request, CurrentActor actor) {
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.START_RITUAL);
    authority.requireAvailable();
    return transactions.execute(
        request.planId(),
        () -> {
          var prior = starts.find(request.operationId());
          if (prior.isPresent()) {
            if (!prior.get().request().equals(request)
                || !prior.get().actorId().equals(actor.userId().toString())) {
              throw new DomainValidationException(
                  Map.of("operationId", List.of("ritual start replay conflicts")));
            }
            return prior.get();
          }
          var plan = seasons.get(request.planId());
          var chief =
              com.seasonplan.ritual.domain.RitualLaunchRules.requireChiefSanction(
                  approvals
                      .currentSanction(plan.id(), plan.materialRevision())
                      .filter(value -> !starts.usedChiefSanction(value.id())));
          var sanction = authority.authorize(plan, actor);
          com.seasonplan.ritual.domain.RitualLaunchRules.requireRevision(
              plan, sanction.approvedRevision());
          var session = engine.start(request.planId(), role, actor.userId().toString());
          var receipt =
              new Started(
                  request,
                  actor.userId().toString(),
                  sanction.approvedRevision(),
                  sanction.sanctionId(),
                  sanction.policyVersion(),
                  LaunchOutcome.STARTED,
                  session);
          starts.insert(receipt, chief.id());
          return receipt;
        });
  }
}
