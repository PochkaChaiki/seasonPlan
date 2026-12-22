package com.seasonplan.season.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.PlanningPolicyUnavailableException;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import com.seasonplan.season.application.port.ApprovalConditionPolicy;
import com.seasonplan.season.application.port.ApprovalEvidenceStore;
import com.seasonplan.season.application.port.CalendarRenewalPolicy;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.ApprovalEvidenceRules;
import com.seasonplan.season.domain.PlanningAcceptance;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.shared.domain.ExecutionTime;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Coordinates season approval evidence operations. */
public final class SeasonApprovalEvidenceService implements SeasonApprovalEvidence {
  private final SeasonPlanRepository plans;
  private final ApprovalEvidenceStore store;
  private final CommandTransaction transactions;
  private final ReferenceData reference;
  private final ApprovalConditionPolicy conditions;
  private final CalendarRenewalPolicy renewal;
  private final AuditTrail audit;
  private final Clock clock;

  /** Creates a season approval evidence service with its required collaborators. */
  public SeasonApprovalEvidenceService(
      SeasonPlanRepository plans,
      ApprovalEvidenceStore store,
      CommandTransaction transactions,
      ReferenceData reference,
      ApprovalConditionPolicy conditions,
      CalendarRenewalPolicy renewal,
      AuditTrail audit,
      Clock clock) {
    this.plans = plans;
    this.store = store;
    this.transactions = transactions;
    this.reference = reference;
    this.conditions = conditions;
    this.renewal = renewal;
    this.audit = audit;
    this.clock = clock;
  }

  @Override
  public ConditionReceipt satisfy(
      UUID planId, long revision, String key, String referenceId, CurrentActor actor) {
    return transactions.execute(
        planId,
        () -> {
          var plan = currentPlan(planId, revision);
          var condition = ApprovalEvidenceRules.requireCondition(plan, key, actor, referenceId);
          UUID approval = approval(plan).editVersion();
          var prior =
              store.conditions(approval).stream()
                  .filter(receipt -> receipt.conditionKey().equals(key))
                  .findFirst();
          if (prior.isPresent()) {
            ApprovalEvidenceRules.requireSameDecision(
                prior.get().actorId().equals(actor.userId())
                    && prior.get().evidenceReference().equals(referenceId));
            return prior.get();
          }
          String version =
              ApprovalEvidenceRules.requireVersion(
                  conditions == null ? null : conditions.version(), "approval-condition");
          conditions.requireValid(SeasonFactMapper.facts(plan), condition, referenceId, actor);
          var receipt =
              new ConditionReceipt(
                  approval,
                  key,
                  referenceId,
                  version,
                  actor.userId(),
                  ExecutionTime.canonical(clock.instant()));
          store.append(receipt);
          audit.appendForObject(
              planId,
              approval.toString(),
              AuditAction.APPROVAL_CONDITION_SATISFIED,
              actor.userId().toString(),
              key + " policy=" + version);
          return receipt;
        });
  }

  @Override
  public CalendarRenewal renewCalendar(UUID planId, long revision, CurrentActor actor) {
    ApprovalEvidenceRules.requireRole(actor, ActorRole.CHIEF_GUARDIAN);
    final String version = renewalVersion();
    var before = currentPlan(planId, revision);
    var approved = approval(before);
    UUID previous = latestCalendar(approved);
    if (previous == null) {
      throw new ReferenceUnavailableException("approval-calendar-receipt");
    }
    var prior =
        reference
            .evidence(previous)
            .orElseThrow(() -> new ReferenceUnavailableException("approval-calendar-receipt"));
    var scope = SeasonCalendarEvidence.scope(before);
    ApprovalEvidenceRules.requireSameDecision(prior.evidence().request().equals(scope));
    renewal.requireAuthorized(SeasonFactMapper.facts(before), prior, actor);
    // Network evaluation happens before the season write transaction; an orphan receipt is not a
    // renewal.
    var replacement = reference.evaluate(scope);
    return transactions.execute(
        planId,
        () -> {
          var current = currentPlan(planId, revision);
          var currentApproval = approval(current);
          ApprovalEvidenceRules.requireSameDecision(
              approved.editVersion().equals(currentApproval.editVersion())
                  && previous.equals(latestCalendar(currentApproval))
                  && scope.equals(SeasonCalendarEvidence.scope(current))
                  && version.equals(renewalVersion()));
          var facts = SeasonFactMapper.facts(current);
          renewal.requireAuthorized(facts, prior, actor);
          ApprovalEvidenceRules.requireNewerReceipt(prior, replacement);
          reference.requireCurrent(replacement.id(), scope);
          renewal.requireReplacement(facts, prior, replacement, actor);
          var link =
              new CalendarRenewal(
                  approved.editVersion(),
                  previous,
                  replacement.id(),
                  version,
                  actor.userId(),
                  ExecutionTime.canonical(clock.instant()));
          store.append(link);
          audit.appendForObject(
              planId,
              link.receiptId().toString(),
              AuditAction.SEASON_CALENDAR_RENEWED,
              actor.userId().toString(),
              "approval=" + link.approvalId() + " previous=" + previous + " policy=" + version);
          return link;
        });
  }

  @Override
  public LaunchSanction sanction(UUID planId, long revision, UUID operationId, CurrentActor actor) {
    ApprovalEvidenceRules.requireRole(actor, ActorRole.CHIEF_GUARDIAN);
    ApprovalEvidenceRules.requireOperationId(operationId);
    return transactions.execute(
        planId,
        () -> {
          var plan = currentPlan(planId, revision);
          UUID approval = approval(plan).editVersion();
          var prior = store.sanction(operationId);
          if (prior.isPresent()) {
            ApprovalEvidenceRules.requireSameDecision(
                prior.get().approvalId().equals(approval)
                    && prior.get().actorId().equals(actor.userId()));
            return prior.get();
          }
          var sanction =
              new LaunchSanction(
                  operationId,
                  planId,
                  approval,
                  revision,
                  actor.userId(),
                  ExecutionTime.canonical(clock.instant()));
          store.append(sanction);
          audit.appendForObject(
              planId,
              sanction.id().toString(),
              AuditAction.RITUAL_LAUNCH_SANCTIONED,
              actor.userId().toString(),
              "approval=" + approval + " revision=" + revision);
          return sanction;
        });
  }

  @Override
  public List<ConditionReceipt> validConditions(UUID planId) {
    var plan = ServiceSupport.plan(plans, planId);
    if (plan.approvalConditions().isEmpty()) {
      return List.of();
    }
    return plans
        .approvedAcceptance(planId, plan.materialRevision())
        .map(PlanningAcceptance::editVersion)
        .map(store::conditions)
        .orElseGet(List::of);
  }

  @Override
  public Optional<LaunchSanction> currentSanction(UUID planId, long revision) {
    return plans
        .approvedAcceptance(planId, revision)
        .flatMap(value -> store.latestSanction(value.editVersion()));
  }

  private SeasonPlan currentPlan(UUID id, long revision) {
    var plan = ServiceSupport.plan(plans, id);
    ApprovalEvidenceRules.requirePreparationState(plan);
    ApprovalEvidenceRules.requireRevision(plan, revision);
    return plan;
  }

  private PlanningAcceptance approval(SeasonPlan plan) {
    return plans
        .approvedAcceptance(plan.id(), plan.materialRevision())
        .orElseThrow(() -> new PlanningPolicyUnavailableException("approval-evidence"));
  }

  private UUID latestCalendar(PlanningAcceptance approval) {
    return store
        .latestCalendar(approval.editVersion())
        .map(CalendarRenewal::receiptId)
        .orElse(approval.calendarReceiptId());
  }

  private String renewalVersion() {
    return ApprovalEvidenceRules.requireVersion(
        renewal == null ? null : renewal.version(), "calendar-renewal");
  }
}
