package com.seasonplan.work.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.api.AssignmentParticipation;
import com.seasonplan.work.api.ParticipantQueries;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.TaskPreparationPolicy;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Season lock precedes the participant lock, as in preparation and readiness commands. */
public final class AssignmentParticipationService implements AssignmentParticipation {
  private final MagicTaskRepository tasks;
  private final FairyAssignmentRepository assignments;
  private final ParticipantAccountLink accounts;
  private final ParticipantQueries participants;
  private final SeasonQueries seasons;
  private final AuditTrail audit;
  private final CommandTransaction transactions;
  private final Clock clock;

  /** Creates an assignment participation service with its required collaborators. */
  public AssignmentParticipationService(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      ParticipantAccountLink accounts,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      ParticipantQueries participants) {
    this.participants = participants;
    this.tasks = tasks;
    this.assignments = assignments;
    this.accounts = accounts;
    this.seasons = seasons;
    this.audit = audit;
    this.transactions = transactions;
    this.clock = clock;
  }

  @Override
  public AssignmentFacts confirm(UUID taskId, UUID assignmentId, CurrentActor actor) {
    if (!actor.roles().contains(ActorRole.FAIRY_PARTICIPANT)) {
      throw denied();
    }
    String participant =
        accounts
            .participantForAccount(actor.userId())
            .orElseThrow(AssignmentParticipationService::denied);
    UUID planId = task(taskId).seasonPlanId();
    return transactions.execute(
        planId,
        () -> {
          var assignment =
              assignments.findByMagicTaskId(taskId).stream()
                  .filter(a -> a.id().equals(assignmentId))
                  .findFirst()
                  .orElseThrow(
                      () -> new NotFoundException("assignment not found: " + assignmentId));
          if (!participant.equals(assignment.fairyId())) {
            throw denied();
          }
          if (assignment.status() == AssignmentStatus.SUPERSEDED) {
            throw new AssignmentParticipation.Superseded();
          }
          var plan = seasons.get(planId);
          MagicTask task = task(taskId);
          TaskPreparationPolicy.requirePlanStatus(plan.status(), false);
          TaskPreparationPolicy.requireAssignmentMutable(task, plan.executionRules());
          assignments.lockParticipants(List.of(participant));
          if (assignment.status() == AssignmentStatus.CONFIRMED) {
            return WorkFactMapper.assignment(assignment);
          }
          var assignedTasks =
              assignments.findConfirmedByFairyId(participant).stream()
                  .map(a -> task(a.magicTaskId()))
                  .toList();
          TaskPreparationPolicy.requireReschedulable(taskId, task.timeWindow(), assignedTasks);
          // Reuse domain talent validation; a proposed assignment is not evidence of present
          // compatibility.
          TaskPreparationPolicy.assignment(
              assignmentId,
              task,
              participant,
              assignment.role(),
              assignment.talent(),
              AssignmentStatus.CONFIRMED,
              false,
              clock.instant());
          ProvisionedParticipantEligibility.require(participants, participant, task);
          assignment.confirm(clock.instant());
          assignments.save(assignment, actor.userId().toString());
          accounts.recordConfirmation(assignmentId, actor.userId(), assignment.confirmedAt());
          audit.appendForObject(
              planId,
              assignmentId.toString(),
              AuditAction.FAIRY_PARTICIPATION_CONFIRMED,
              actor.userId().toString(),
              assignmentId.toString());
          return WorkFactMapper.assignment(assignment);
        });
  }

  private MagicTask task(UUID id) {
    return tasks
        .findById(id)
        .orElseThrow(() -> new NotFoundException("magic task not found: " + id));
  }

  private static AccessDeniedForRoleException denied() {
    return new AccessDeniedForRoleException("linked participant account required");
  }
}
