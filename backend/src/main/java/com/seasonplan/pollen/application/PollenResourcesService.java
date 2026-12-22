package com.seasonplan.pollen.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.api.PollenResources;
import com.seasonplan.pollen.application.port.PollenAmendmentPolicy;
import com.seasonplan.pollen.application.port.PollenDemandHistory;
import com.seasonplan.pollen.application.port.PollenDemandPolicy;
import com.seasonplan.pollen.application.port.PollenDemandReceipts;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenIntentPolicy;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.ExecutionTime;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Coordinates pollen resources operations. */
public final class PollenResourcesService implements PollenResources {
  private final PollenService pollen;
  private final PollenDemandReceipts receipts;
  private final PollenDemandHistory history;
  private final PollenDemandPolicy demand;
  private final PollenAmendmentPolicy amendments;
  private final SeasonQueries seasons;
  private final CommandTransaction transactions;
  private final AuditTrail audit;
  private final Clock clock;

  /** Creates a pollen resources service with its required collaborators. */
  public PollenResourcesService(
      PollenService pollen,
      PollenDemandReceipts receipts,
      PollenDemandHistory history,
      PollenDemandPolicy demand,
      PollenAmendmentPolicy amendments,
      SeasonQueries seasons,
      CommandTransaction transactions,
      AuditTrail audit,
      Clock clock) {
    this.pollen = pollen;
    this.receipts = receipts;
    this.history = history;
    this.demand = demand;
    this.amendments = amendments;
    this.seasons = seasons;
    this.transactions = transactions;
    this.audit = audit;
    this.clock = clock;
  }

  @Override
  public Calculation calculate(Calculate command, CurrentActor actor) {
    LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.REQUEST_POLLEN);
    return transactions.execute(
        command.planId(),
        () -> {
          var plan = seasons.get(command.planId());
          var prior = receipts.find(command.operationId());
          if (prior.isPresent()) {
            var result = prior.get();
            if (!result.command().equals(command) || !result.actorId().equals(actor.userId())) {
              throw new DomainValidationException(
                  Map.of("operationId", List.of("Demand calculation replay conflicts")));
            }
            return result;
          }
          PollenIntentPolicy.requireMutable(plan.status());
          if (plan.status() == com.seasonplan.season.domain.SeasonPlanStatus.DRAFT
              || plan.status() == null) {
            throw new DomainValidationException(
                Map.of("status", List.of("Demand calculation requires a submitted season")));
          }
          PollenIntentPolicy.requireRevision(command.materialRevision(), plan.materialRevision());
          var input = new DemandInput(plan, history.archivedUsage());
          var estimate = demand.calculate(input, actor);
          if (estimate == null) {
            throw new PollenPolicyUnavailableException("pollen-demand-v1");
          }
          var result =
              new Calculation(
                  command,
                  input,
                  estimate,
                  actor.userId(),
                  ExecutionTime.canonical(clock.instant()));
          receipts.insert(result);
          audit.append(
              plan.id(),
              AuditAction.POLLEN_DEMAND_CALCULATED,
              actor.userId().toString(),
              "operation="
                  + command.operationId()
                  + " revision="
                  + plan.materialRevision()
                  + " policy="
                  + estimate.policyVersion());
          return result;
        });
  }

  @Override
  public Amended amend(Amend command, CurrentActor actor) {
    return pollen.amend(command, amendments, actor);
  }

  @Override
  public Operation operation(UUID planId, UUID operationId) {
    return pollen.operation(planId, operationId);
  }

  @Override
  public Optional<Clearance> cancellationClearance(UUID planId) {
    return pollen.cancellationClearance(planId);
  }

  @Override
  public PollenCapacity capacity() {
    return pollen.capacity();
  }

  @Override
  public Resources resources(UUID planId) {
    return transactions.execute(
        planId,
        () -> {
          var plan = seasons.get(planId);
          var latest = pollen.findLatestBySeasonPlanId(planId).map(pollen::facts).orElse(null);
          var confirmed =
              pollen
                  .findAuthoritativeConfirmedBySeasonPlanId(planId)
                  .map(pollen::facts)
                  .orElse(null);
          return new Resources(
              planId,
              plan.materialRevision(),
              latest,
              confirmed,
              pollen.unresolvedId(planId).orElse(null));
        });
  }
}
