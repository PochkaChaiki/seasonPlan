package com.seasonplan.response.application;

import com.seasonplan.identity.api.*;
import com.seasonplan.response.api.*;
import com.seasonplan.response.application.port.*;
import com.seasonplan.response.domain.*;
import com.seasonplan.season.api.*;
import java.time.Clock;
import java.util.*;

public final class ResponseCommandService implements ResponseCommands {
  private final IncidentResponseService owner;
  private final SeasonQueries seasons;
  private final ResponseQueries queries;
  private final ResponseHistoryRepository history;
  private final CommandTransaction tx;
  private final ResponseOperationPolicy policy;
  private final Clock clock;

  public ResponseCommandService(
      IncidentResponseService owner,
      SeasonQueries seasons,
      ResponseQueries queries,
      ResponseHistoryRepository history,
      CommandTransaction tx,
      ResponseOperationPolicy policy,
      Clock clock) {
    this.owner = owner;
    this.seasons = seasons;
    this.queries = queries;
    this.history = history;
    this.tx = tx;
    this.policy = policy;
    this.clock = clock;
  }

  public Change execute(Command c, CurrentActor actor) {
    var permission =
        switch (c.kind()) {
          case REGISTER, UPDATE_DETAILS -> LifecyclePermission.REGISTER_INCIDENT;
          case CLASSIFY -> LifecyclePermission.OVERRIDE_SEVERITY;
          case CREATE_CORRECTION -> LifecyclePermission.CREATE_CORRECTION;
          case PROGRESS -> LifecyclePermission.CHANGE_CORRECTION;
          case RESOLVE -> LifecyclePermission.RESOLVE_INCIDENT;
          case REOPEN -> LifecyclePermission.REOPEN_INCIDENT;
        };
    var role = LifecycleAccessPolicy.roleFor(actor, permission);
    policy.requireAvailable();
    return tx.execute(
        c.planId(),
        () -> {
          var prior = history.find(c.operationId());
          if (prior.isPresent()) {
            ResponseCommandRules.requireReplay(prior.get(), c, actor.userId().toString());
            return prior.get();
          }
          var plan = seasons.get(c.planId());
          IncidentResponsePolicy.requireMutableSeason(plan.status());
          var incidents = queries.incidentsForPlan(c.planId());
          var actions = queries.correctionsForPlan(c.planId());
          if (c.incidentId() != null) ResponseCommandRules.incident(c, incidents);
          if (c.actionId() != null) ResponseCommandRules.requireAction(c, actions);
          var decision = policy.evaluate(c, plan, incidents, actions, actor);
          String actorId = actor.userId().toString();
          MagicIncident incident = null;
          CorrectionAction action = null;
          switch (c.kind()) {
            case REGISTER ->
                incident =
                    owner.registerClassified(
                        c.planId(),
                        c.type(),
                        Objects.requireNonNull(decision.registrationSeverity()),
                        c.cause(),
                        c.consequences(),
                        role,
                        actorId);
            case CLASSIFY ->
                incident =
                    owner.overrideSeverity(c.incidentId(), c.severity(), c.reason(), role, actorId);
            case UPDATE_DETAILS ->
                incident =
                    owner.annotateIncident(
                        c.incidentId(), c.cause(), c.consequences(), role, actorId);
            case CREATE_CORRECTION ->
                action =
                    owner.createAction(
                        c.planId(),
                        c.incidentId(),
                        c.description(),
                        c.owner(),
                        c.deadline(),
                        role,
                        actorId);
            case PROGRESS ->
                action = owner.changeAction(c.actionId(), c.progress(), c.reason(), role, actorId);
            case RESOLVE -> incident = owner.resolveIncident(c.incidentId(), role, actorId);
            case REOPEN -> incident = owner.reopenIncident(c.incidentId(), role, actorId);
          }
          var change =
              new Change(c, actorId, clock.instant(), decision.version(), incident, action);
          history.insert(change);
          return change;
        });
  }

  public List<Change> history(UUID plan) {
    seasons.get(plan);
    return List.copyOf(history.history(plan));
  }

  public List<CorrectionAction> corrections(UUID plan) {
    seasons.get(plan);
    return List.copyOf(queries.correctionsForPlan(plan));
  }

  public List<MagicIncident> incidents(UUID plan) {
    seasons.get(plan);
    return List.copyOf(queries.incidentsForPlan(plan));
  }
}
