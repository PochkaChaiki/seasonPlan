package com.seasonplan.season.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.reference.api.NaturalCalendarValidation;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.PlanningPolicyUnavailableException;
import com.seasonplan.season.api.ResourceEvidenceSource;
import com.seasonplan.season.api.SeasonReadiness;
import com.seasonplan.season.api.SeasonTemplates;
import com.seasonplan.season.application.port.LegacyScheduleMapping;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.application.port.SeasonTemplatePolicy;
import com.seasonplan.season.application.port.SeasonWindowConflictPolicy;
import com.seasonplan.season.domain.ApprovalCondition;
import com.seasonplan.season.domain.PlanningAcceptance;
import com.seasonplan.season.domain.PlanningAcceptance.Stage;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.season.domain.SeasonPlanPolicy;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.ValidationSupport;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Plan drafting, review and preparation. Domain objects retain lifecycle transition rules. */
public class SeasonPlanService implements com.seasonplan.season.api.ReservationRejection {
  private final SeasonPlanRepository plans;
  private final ResourceEvidenceSource resources;
  private final AuditTrail audit;
  private final CommandTransaction transactions;
  private final NotificationOutbox outbox;
  private final NaturalCalendarValidation calendar;
  private final Clock clock;
  private final java.util.function.Supplier<ExecutionRuleSnapshot> executionRules;
  private final SeasonReadiness readiness;
  private final SeasonWindowConflictPolicy conflictPolicy;
  private final LegacyScheduleMapping scheduleMapping;
  private final SeasonTemplatePolicy templates;
  private final boolean allowUnclassifiedSchedule;
  private final boolean requireCalendarReceipt;

  /** Creates a season plan service with its required collaborators. */
  public SeasonPlanService(
      SeasonPlanRepository plans,
      ResourceEvidenceSource resources,
      AuditTrail audit,
      CommandTransaction transactions,
      NotificationOutbox outbox,
      NaturalCalendarValidation calendar,
      Clock clock,
      java.util.function.Supplier<ExecutionRuleSnapshot> executionRules,
      SeasonReadiness readiness,
      SeasonWindowConflictPolicy conflictPolicy,
      LegacyScheduleMapping scheduleMapping,
      SeasonTemplatePolicy templates,
      boolean allowUnclassifiedSchedule,
      boolean requireCalendarReceipt) {
    this.plans = plans;
    this.resources = resources;
    this.audit = audit;
    this.transactions = transactions;
    this.outbox = outbox;
    this.calendar = calendar;
    this.clock = clock;
    this.executionRules = java.util.Objects.requireNonNull(executionRules);
    this.readiness = java.util.Objects.requireNonNull(readiness);
    this.conflictPolicy = conflictPolicy;
    this.scheduleMapping = scheduleMapping;
    this.templates = templates;
    this.allowUnclassifiedSchedule = allowUnclassifiedSchedule;
    this.requireCalendarReceipt = requireCalendarReceipt;
  }

  /** Creates the draft. */
  public SeasonPlan createDraft(SeasonPlan draft, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.CREATE_DRAFT);
    return createDraft(draft, actorId, null);
  }

  private SeasonPlan createDraft(SeasonPlan draft, String actorId, String templateProvenance) {
    draft = ServiceSupport.copyDraft(draft);
    SeasonPlanPolicy.validate(draft, List.of());
    final String mapping = resolveSchedule(draft, null);
    ExecutionRuleSnapshot rules;
    try {
      rules = executionRules.get();
    } catch (ReferenceUnavailableException error) {
      throw error;
    } catch (IllegalStateException ex) {
      ServiceSupport.reject(
          "executionRules",
          "Complete versioned execution rules must be configured before creating a plan");
      throw ex;
    }
    SeasonPlanPolicy.requireCatalogSeason(draft, rules, false);
    SeasonPlan created =
        SeasonPlan.createDraft(
            UUID.randomUUID(),
            draft.seasonType(),
            draft.targetTerritories(),
            draft.timeWindows(),
            draft.naturalPhenomenonParameters(),
            draft.targetClimateMetrics(),
            SeasonPlanPolicy.initialReadinessChecklist(),
            actorId,
            clock.instant());
    created.setSchedule(draft.schedule());
    created.pinExecutionRules(rules);
    return transactions.create(
        () -> {
          plans.lockSeasonWindows();
          var acceptance = assess(created, Stage.SAVED, mapping);
          var saved = plans.save(created);
          recordAcceptance(saved, Stage.SAVED, acceptance, actorId);
          audit.append(saved.id(), AuditAction.SEASON_PLAN_CREATED, actorId, templateProvenance);
          return saved;
        });
  }

  /** Updates the draft. */
  public SeasonPlan updateDraft(
      UUID id, UUID expectedVersion, SeasonPlan draft, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.UPDATE_DRAFT);
    return transactions.execute(
        id,
        () -> {
          SeasonPlan existing = ServiceSupport.copy(get(id));
          LifecycleAccessPolicy.requireDraftOwner(role, actorId, existing.createdBy());
          if (expectedVersion == null || !expectedVersion.equals(existing.editVersion())) {
            throw new com.seasonplan.season.api.StalePlanEditException();
          }
          SeasonPlan edited = ServiceSupport.copyDraft(draft);
          SeasonPlanPolicy.validate(edited, List.of());
          final String mapping = resolveSchedule(edited, existing);
          SeasonPlanPolicy.requireCatalogSeason(edited, existing.executionRules(), true);
          existing.updateDraftFieldsFrom(edited, actorId, clock.instant());
          plans.lockSeasonWindows();
          var acceptance = assess(existing, Stage.SAVED, mapping);
          var saved = plans.save(existing);
          recordAcceptance(saved, Stage.SAVED, acceptance, actorId);
          audit.append(id, AuditAction.SEASON_PLAN_UPDATED, actorId, null);
          return saved;
        });
  }

  /** Validates the plan. */
  public LinkedHashMap<String, List<String>> validatePlan(SeasonPlan plan) {
    SeasonPlanPolicy.validate(plan, List.of());
    return SeasonPlanPolicy.validate(plan, calendar.validate(SeasonCalendarEvidence.scope(plan)));
  }

  /** Validates the for review. */
  public void validateForReview(SeasonPlan plan) {
    assess(plan, Stage.VERIFIED, persistedSchedule(plan));
  }

  /** Submits the for approval. */
  public SeasonPlan submitForApproval(UUID id, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.SUBMIT_PLAN);
    return transactions.execute(
        id,
        () -> {
          SeasonPlan plan = get(id);
          LifecycleAccessPolicy.requireDraftOwner(role, actorId, plan.createdBy());
          plans.lockSeasonWindows();
          var acceptance = assess(plan, Stage.SUBMITTED, persistedSchedule(plan));
          plan.submit(actorId, clock.instant());
          var saved = plans.save(plan);
          recordAcceptance(saved, Stage.SUBMITTED, acceptance, actorId);
          var entry = audit.append(id, AuditAction.SEASON_PLAN_SUBMITTED, actorId, null);
          outbox.enqueue(
              new NotificationOutbox.Event(
                  entry.id().toString(),
                  id,
                  entry.action().name(),
                  Set.of(ActorRole.CHIEF_GUARDIAN.name()),
                  Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
                  "Season plan submitted for approval",
                  entry.createdAt()));
          return saved;
        });
  }

  /** Verifies the season plan. */
  public SeasonPlan verify(UUID id, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.VERIFY_PLAN);
    return transactions.execute(
        id,
        () -> {
          SeasonPlan plan = get(id);
          SeasonPlanPolicy.requireVerifiable(plan);
          plans.lockSeasonWindows();
          var acceptance = assess(plan, Stage.VERIFIED, persistedSchedule(plan));
          plan.verify(actorId, clock.instant());
          var saved = commitReview(plan, AuditAction.SEASON_PLAN_VERIFIED, actorId, null);
          recordAcceptance(saved, Stage.VERIFIED, acceptance, actorId);
          return saved;
        });
  }

  /** Approves the season plan. */
  public SeasonPlan approve(UUID id, String comment, ActorRole role, String actorId) {
    return approve(id, comment, List.of(), role, actorId);
  }

  /** Approves the season plan. */
  public SeasonPlan approve(
      UUID id, String comment, List<ApprovalCondition> conditions, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.APPROVE_PLAN);
    return transactions.execute(
        id,
        () -> {
          SeasonPlan plan = get(id);
          SeasonPlanPolicy.requireApprovable(plan);
          plans.lockSeasonWindows();
          var latest = SeasonPlanPolicy.requireReservation(id, resources.latestFor(id));
          SeasonPlanPolicy.requireFundingForApproval(
              id, plan.materialRevision(), latest, resources.confirmedFor(id));
          var acceptance = assess(plan, Stage.APPROVED, persistedSchedule(plan));
          plan.approve(comment, conditions, actorId, clock.instant());
          var saved = commitReview(plan, AuditAction.SEASON_PLAN_APPROVED, actorId, comment);
          recordAcceptance(saved, Stage.APPROVED, acceptance, actorId);
          return saved;
        });
  }

  /** Returns the season plan for revision. */
  public SeasonPlan returnForRevision(UUID id, String comment, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.RETURN_PLAN);
    return transactions.execute(
        id,
        () -> {
          SeasonPlan plan = get(id);
          plan.returnForRevision(comment, actorId, clock.instant());
          return commitReview(plan, AuditAction.SEASON_PLAN_RETURNED, actorId, comment);
        });
  }

  @Override
  public void returnForRejection(Evidence evidence) {
    transactions.execute(
        evidence.planId(),
        () -> {
          var plan = get(evidence.planId());
          if (!SeasonPlanPolicy.canReturnForReservationRejection(
              plan, evidence.materialRevision())) {
            return null;
          }
          var history = audit.entriesFor(plan.id());
          var submission = latestReviewTime(history, AuditAction.SEASON_PLAN_SUBMITTED);
          var lastReturn = latestReviewTime(history, AuditAction.SEASON_PLAN_RETURNED);
          if (SeasonPlanPolicy.currentReservationRejection(evidence, submission, lastReturn)) {
            plan.returnForRevision(evidence.reason(), evidence.actorId(), clock.instant());
            commitReview(
                plan,
                AuditAction.SEASON_PLAN_RETURNED,
                evidence.actorId(),
                evidence.reason(),
                evidence.reason()
                    + " [reservation="
                    + evidence.reservationId()
                    + "; operation="
                    + evidence.operationId()
                    + "]");
          }
          return null;
        });
  }

  private static java.time.Instant latestReviewTime(
      List<AuditLogEntry> history, AuditAction action) {
    return history.stream()
        .filter(entry -> entry.action() == action)
        .map(AuditLogEntry::createdAt)
        .max(java.util.Comparator.naturalOrder())
        .orElse(null);
  }

  /** Copies the draft. */
  public SeasonPlan copyDraft(UUID archivedId, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.CREATE_DRAFT);
    SeasonPlan source = get(archivedId);
    SeasonPlanPolicy.requireTemplateSource(source.status());
    String version = requireTemplates();
    if (!templates.mayCopy(actorId, archived(source))) {
      throw new AccessDeniedForRoleException("Archived template access denied");
    }
    return createDraft(source, actorId, "template:" + archivedId + ":" + version);
  }

  /** Suggests the templates. */
  public SeasonTemplates.Suggestions suggestTemplates(
      SeasonPlan proposal, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.CREATE_DRAFT);
    final String version = requireTemplates();
    proposal = ServiceSupport.copyDraft(proposal);
    SeasonPlanPolicy.validate(proposal, List.of());
    resolveSchedule(proposal, null);
    SeasonPlanPolicy.validate(proposal, List.of());
    var visible =
        plans.findAll().stream()
            .filter(plan -> plan.status() == SeasonPlanStatus.ARCHIVED)
            .map(SeasonPlanService::archived)
            .filter(source -> templates.mayCopy(actorId, source))
            .toList();
    var candidates = new LinkedHashMap<UUID, SeasonTemplatePolicy.Archived>();
    visible.forEach(source -> candidates.put(source.id(), source));
    var proposedRanking = templates.rank(actorId, proposal.materialSnapshot(), visible);
    if (proposedRanking == null || proposedRanking.stream().anyMatch(java.util.Objects::isNull)) {
      throw new PlanningPolicyUnavailableException("season-template");
    }
    var ranked = List.copyOf(proposedRanking);
    if (ranked.stream().distinct().count() != ranked.size()
        || !candidates.keySet().containsAll(ranked)) {
      throw new PlanningPolicyUnavailableException("season-template");
    }
    return new SeasonTemplates.Suggestions(
        version,
        ranked.stream()
            .map(id -> new SeasonTemplates.Candidate(id, candidates.get(id).material()))
            .toList());
  }

  private String requireTemplates() {
    if (templates == null) {
      throw new PlanningPolicyUnavailableException("season-template");
    }
    return requireVersion(templates.version(), "season-template");
  }

  private static SeasonTemplatePolicy.Archived archived(SeasonPlan plan) {
    return new SeasonTemplatePolicy.Archived(plan.id(), plan.createdBy(), plan.materialSnapshot());
  }

  /** Reviews the history. */
  public List<AuditLogEntry> reviewHistory(UUID id, CurrentActor actor) {
    requireHistoryAccess(id, actor);
    return audit.entriesFor(id);
  }

  /** Returns material evidence for a caller with review history access. */
  public List<com.seasonplan.season.domain.MaterialRevision> materialHistory(
      UUID id, CurrentActor actor) {
    requireHistoryAccess(id, actor);
    return plans.materialHistory(id);
  }

  private void requireHistoryAccess(UUID id, CurrentActor actor) {
    String creator =
        plans
            .findHistoryCreator(id)
            .orElseThrow(
                () ->
                    new com.seasonplan.shared.application.NotFoundException(
                        "season plan not found: " + id));
    LifecycleAccessPolicy.requireReviewHistory(actor, creator);
  }

  /** Calculates the checklist. */
  public Map<String, List<String>> calculateChecklist(UUID seasonPlanId) {
    return SeasonPlanPolicy.readinessErrors(readiness.blockers(seasonPlanId));
  }

  /** Completes the item. */
  public SeasonPlan completeItem(UUID seasonPlanId, String key, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.COMPLETE_CHECKLIST);
    return transactions.execute(
        seasonPlanId,
        () -> {
          SeasonPlan plan = get(seasonPlanId);
          plan.completeReadinessChecklistItem(key, actorId, clock.instant());
          return plans.save(plan);
        });
  }

  /** Marks the season plan as ritual ready. */
  public SeasonPlan markRitualReady(UUID id, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.MARK_RITUAL_READY);
    return transactions.execute(
        id,
        () -> {
          SeasonPlan plan = get(id);
          var assessment = readiness.assess(id);
          if (!assessment.criticalIncidents().isEmpty()) {
            ServiceSupport.reject(
                "incidents", "unresolved critical incidents block ritual readiness");
          }
          SeasonPlanPolicy.requireReady(SeasonPlanPolicy.readinessErrors(assessment.blockers()));
          var checkedAt = clock.instant();
          plan.markRitualReady(actorId, checkedAt);
          var saved = plans.save(plan);
          plans.recordReadiness(
              new com.seasonplan.season.domain.ReadinessEvidence(
                  id,
                  saved.materialRevision(),
                  saved.editVersion(),
                  actorId,
                  checkedAt,
                  SeasonFactMapper.facts(saved).readinessChecklist(),
                  saved.approvalConditions(),
                  assessment));
          audit.append(id, AuditAction.SEASON_MARKED_RITUAL_READY, actorId, null);
          return saved;
        });
  }

  /** Returns the season plan by ID. */
  public SeasonPlan get(UUID id) {
    return ServiceSupport.plan(plans, id);
  }

  /** Lists the plans. */
  public List<SeasonPlan> listPlans() {
    return plans.findAll();
  }

  private String resolveSchedule(SeasonPlan plan, SeasonPlan previous) {
    if (plan.schedule() != null) {
      return "explicit-v1";
    }
    if (previous != null
        && previous.schedule() != null
        && SeasonPlanPolicy.sameUntypedMaterial(previous, plan)) {
      plan.setSchedule(previous.schedule());
      return "retained-v1";
    }
    if (scheduleMapping != null) {
      String version = requireVersion(scheduleMapping.version(), "legacy-schedule-mapping");
      var schedule = scheduleMapping.map(plan.materialSnapshot());
      if (schedule == null) {
        throw new PlanningPolicyUnavailableException("legacy-schedule-mapping");
      }
      plan.setSchedule(schedule);
      return version;
    }
    if (!allowUnclassifiedSchedule || (previous != null && previous.schedule() != null)) {
      throw new PlanningPolicyUnavailableException("legacy-schedule-mapping");
    }
    return "educational-unclassified-v1";
  }

  private String persistedSchedule(SeasonPlan plan) {
    if (plan.schedule() != null) {
      return "retained-v1";
    }
    if (!allowUnclassifiedSchedule) {
      throw new PlanningPolicyUnavailableException("legacy-schedule-mapping");
    }
    return "educational-unclassified-v1";
  }

  private record Acceptance(
      UUID receipt,
      String conflictVersion,
      String scheduleProvenance,
      java.time.Instant checkedAt) {}

  private Acceptance assess(SeasonPlan plan, Stage stage, String scheduleProvenance) {
    SeasonPlanPolicy.validate(plan, List.of());
    if (!allowUnclassifiedSchedule
        && (plan.executionRules() == null || !plan.executionRules().hasApprovedSeasonalCatalog())) {
      throw new PlanningPolicyUnavailableException("seasonal-catalog");
    }
    if (conflictPolicy == null) {
      throw new PlanningPolicyUnavailableException("season-window-conflicts");
    }
    final String version = requireVersion(conflictPolicy.version(), "season-window-conflicts");
    var others =
        plans.findAll().stream()
            .filter(other -> !plan.id().equals(other.id()))
            .map(SeasonPlan::windowCandidate)
            .toList();
    var conflicts = conflictPolicy.conflicts(stage, plan.windowCandidate(), others);
    if (conflicts == null) {
      throw new PlanningPolicyUnavailableException("season-window-conflicts");
    }
    ValidationSupport.throwIfAny(new LinkedHashMap<>(conflicts));
    var request = SeasonCalendarEvidence.scope(plan);
    var result = calendar.assess(request);
    SeasonPlanPolicy.validate(plan, result.findings());
    var now = clock.instant();
    var receipt = result.receipt();
    if (receipt != null) {
      try {
        receipt.evidence().requireScope(request, now);
      } catch (IllegalArgumentException mismatch) {
        throw new ReferenceUnavailableException("calendar-receipt");
      }
      SeasonPlanPolicy.validate(plan, receipt.evidence().findings());
    } else if (requireCalendarReceipt) {
      throw new ReferenceUnavailableException("calendar-receipt");
    }
    return new Acceptance(receipt == null ? null : receipt.id(), version, scheduleProvenance, now);
  }

  private void recordAcceptance(SeasonPlan saved, Stage stage, Acceptance result, String actorId) {
    plans.recordAcceptance(
        new PlanningAcceptance(
            saved.id(),
            saved.materialRevision(),
            saved.editVersion(),
            stage,
            result.receipt(),
            result.conflictVersion(),
            result.scheduleProvenance(),
            actorId,
            result.checkedAt()));
  }

  private static String requireVersion(String version, String policy) {
    if (version == null || version.isBlank()) {
      throw new PlanningPolicyUnavailableException(policy);
    }
    return version;
  }

  /** Review decisions retain their atomic plan/audit/outbox transaction. */
  private SeasonPlan commitReview(
      SeasonPlan plan, AuditAction action, String actorId, String comment) {
    return commitReview(plan, action, actorId, comment, comment);
  }

  private SeasonPlan commitReview(
      SeasonPlan plan, AuditAction action, String actorId, String comment, String auditComment) {
    SeasonPlan saved = plans.save(plan);
    AuditLogEntry entry = audit.append(plan.id(), action, actorId, auditComment);
    outbox.enqueue(
        new NotificationOutbox.Event(
            entry.id().toString(),
            plan.id(),
            action.name(),
            SeasonPlanPolicy.reviewRecipients(plan),
            Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
            comment == null ? "" : comment,
            clock.instant()));
    return saved;
  }
}
