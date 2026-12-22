package com.seasonplan.work.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.ExecutionTime;
import com.seasonplan.work.api.AssignmentReplanning;
import com.seasonplan.work.api.ParticipantQueries;
import com.seasonplan.work.api.ReplacementFacts;
import com.seasonplan.work.api.ReplacementRequest;
import com.seasonplan.work.application.port.AssignmentReplacementPolicy;
import com.seasonplan.work.application.port.AssignmentReplacementRepository;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.domain.AssignmentReplacementRules;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.ParticipantRules;
import com.seasonplan.work.domain.TaskPreparationPolicy;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Coordinates assignment replanning operations. */
public final class AssignmentReplanningService implements AssignmentReplanning {
  private final MagicTaskRepository tasks;
  private final FairyAssignmentRepository assignments;
  private final AssignmentReplacementRepository replacements;
  private final ParticipantQueries participants;
  private final SeasonQueries seasons;
  private final AuditTrail audit;
  private final CommandTransaction transactions;
  private final Clock clock;
  private final AssignmentReplacementPolicy policy;
  private final AssignmentConfirmationNotices notices;

  /** Creates an assignment replanning service with its required collaborators. */
  public AssignmentReplanningService(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      AssignmentReplacementRepository replacements,
      ParticipantQueries participants,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      AssignmentReplacementPolicy policy,
      AssignmentConfirmationNotices notices) {
    this.tasks = tasks;
    this.assignments = assignments;
    this.replacements = replacements;
    this.participants = participants;
    this.seasons = seasons;
    this.audit = audit;
    this.transactions = transactions;
    this.clock = clock;
    this.policy = policy;
    this.notices = notices;
  }

  @Override
  public ReplacementFacts replace(ReplacementRequest request, CurrentActor actor) {
    policy.require(actor);
    UUID planId = task(request.taskId()).seasonPlanId();
    return transactions.execute(
        planId,
        () -> {
          var prior = replacements.find(request.operationId());
          if (prior.isPresent()) {
            AssignmentReplacementRules.requireReplay(
                prior.get(), request, actor.userId().toString());
            return prior.get();
          }
          var task = task(request.taskId());
          var plan = seasons.get(planId);
          TaskPreparationPolicy.requirePlanStatus(plan.status(), false);
          TaskPreparationPolicy.requireAssignmentMutable(task, plan.executionRules());
          var old =
              assignments.findByMagicTaskId(task.id()).stream()
                  .filter(a -> a.id().equals(request.assignmentId()))
                  .findFirst()
                  .orElseThrow(() -> new NotFoundException("assignment not found"));
          AssignmentReplacementRules.requireCurrent(old);
          assignments.lockParticipants(
              List.of(old.fairyId(), request.participantId()).stream()
                  .distinct()
                  .sorted()
                  .toList());
          var participant = participants.get(request.participantId());
          ParticipantRules.requireAvailable(participant, task);
          var scheduled =
              assignments.findConfirmedByFairyId(participant.id()).stream()
                  .map(a -> task(a.magicTaskId()))
                  .toList();
          TaskPreparationPolicy.requireReschedulable(task.id(), task.timeWindow(), scheduled);
          var replacement =
              TaskPreparationPolicy.assignment(
                  UUID.randomUUID(),
                  task,
                  participant.id(),
                  old.role(),
                  task.requiredTalent(),
                  AssignmentStatus.PROPOSED,
                  false,
                  clock.instant());
          old.supersede();
          assignments.save(old, actor.userId().toString());
          assignments.save(replacement, actor.userId().toString());
          var facts =
              new ReplacementFacts(
                  request,
                  replacement.id(),
                  actor.userId().toString(),
                  ExecutionTime.canonical(clock.instant()),
                  policy.version());
          replacements.insert(facts);
          var entry =
              audit.appendForObject(
                  planId,
                  replacement.id().toString(),
                  AuditAction.FAIRY_ASSIGNMENT_REPLACED,
                  actor.userId().toString(),
                  request.operationId().toString());
          notices.proposed(planId, replacement, actor.userId().toString(), entry.createdAt());
          return facts;
        });
  }

  private MagicTask task(UUID id) {
    return tasks
        .findById(id)
        .orElseThrow(() -> new NotFoundException("magic task not found: " + id));
  }
}
