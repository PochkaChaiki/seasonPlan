package com.seasonplan.work.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.MagicTaskStatus;
import com.seasonplan.work.domain.TaskPreparationPolicy;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Work command orchestration. Business decisions are delegated to the work domain. */
public class MagicTaskService {
  private final MagicTaskRepository tasks;
  private final FairyAssignmentRepository assignments;
  private final SeasonQueries seasons;
  private final AuditTrail audit;
  private final CommandTransaction transactions;
  private final Clock clock;
  private final com.seasonplan.season.api.EmergencyRestrictions emergency;

  private final AssignmentConfirmationNotices notices;
  private final com.seasonplan.work.api.ParticipantQueries participants;

  /** Creates a magic task service with its required collaborators. */
  public MagicTaskService(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      com.seasonplan.season.api.EmergencyRestrictions emergency,
      AssignmentConfirmationNotices notices,
      com.seasonplan.work.api.ParticipantQueries participants) {
    this.participants = participants;
    this.emergency = emergency;
    this.notices = notices;
    this.tasks = tasks;
    this.assignments = assignments;
    this.seasons = seasons;
    this.audit = audit;
    this.transactions = transactions;
    this.clock = clock;
  }

  /** Creates the task. */
  public MagicTask createTask(UUID planId, MagicTask draft, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.CREATE_TASK);
    return transactions.execute(
        planId,
        () -> {
          var plan = seasons.get(planId);
          TaskPreparationPolicy.requirePlanStatus(plan.status(), true);
          TaskPreparationPolicy.validateCreation(draft, plan.executionRules());
          TaskPreparationPolicy.initialize(draft, UUID.randomUUID(), planId);
          MagicTask saved = tasks.save(draft, actorId);
          audit.appendForObject(
              planId,
              saved.id().toString(),
              AuditAction.MAGIC_TASK_CREATED,
              actorId,
              draft.title());
          return saved;
        });
  }

  /** Updates the task. */
  public MagicTask updateTask(UUID id, MagicTask draft, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.UPDATE_TASK);
    UUID planId = get(id).seasonPlanId();
    return transactions.execute(
        planId,
        () -> {
          MagicTask existing = get(id);
          var plan = seasons.get(planId);
          TaskPreparationPolicy.requirePlanStatus(plan.status(), false);
          var attached = assignments.findByMagicTaskId(id);
          TaskPreparationPolicy.validateUpdate(existing, draft, plan.executionRules(), attached);
          if (draft.status() == MagicTaskStatus.COMPLETED) {
            TaskPreparationPolicy.requireCompletionSeason(plan.status());
          }
          if (draft.status() == MagicTaskStatus.COMPLETED) {
            emergency.requireAllowed(
                plan,
                new com.seasonplan.season.api.EmergencyRestrictions.Attempt(
                    com.seasonplan.season.api.EmergencyRestrictions.Operation.TASK_COMPLETE,
                    id,
                    draft.category()),
                java.util.Set.of(role),
                actorId);
          }
          var confirmed = TaskPreparationPolicy.confirmedParticipants(attached);
          var affected =
              TaskPreparationPolicy.changedEligibilityParticipants(existing, draft, attached);
          assignments.lockParticipants(
              java.util.stream.Stream.concat(confirmed.stream(), affected.stream())
                  .distinct()
                  .sorted()
                  .toList());
          affected.forEach(
              idToCheck ->
                  ProvisionedParticipantEligibility.require(participants, idToCheck, draft));
          for (String participant : confirmed) {
            TaskPreparationPolicy.requireReschedulable(
                id, draft.timeWindow(), assignedTasks(participant));
          }
          existing.updateFrom(draft);
          MagicTask saved = tasks.save(existing, actorId);
          audit.appendForObject(
              planId, id.toString(), AuditAction.MAGIC_TASK_UPDATED, actorId, id.toString());
          return saved;
        });
  }

  /** Updates the task statuses. */
  public List<MagicTask> updateTaskStatuses(
      UUID planId, List<UUID> ids, MagicTaskStatus status, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.UPDATE_TASK);
    return transactions.execute(
        planId,
        () -> {
          if (ids == null
              || ids.isEmpty()
              || ids.stream().anyMatch(Objects::isNull)
              || new HashSet<>(ids).size() != ids.size()
              || status == null) {
            throw new com.seasonplan.shared.domain.DomainValidationException(
                Map.of(
                    "tasks",
                    List.of("a nonempty list of distinct task ids and a status are required")));
          }
          var plan = seasons.get(planId);
          TaskPreparationPolicy.requirePlanStatus(plan.status(), false);
          var current = new ArrayList<MagicTask>();
          var drafts = new ArrayList<MagicTask>();
          for (UUID id : ids) {
            MagicTask task = get(id);
            if (!planId.equals(task.seasonPlanId())) {
              throw new com.seasonplan.shared.domain.DomainValidationException(
                  Map.of("tasks", List.of("all tasks must belong to the plan")));
            }
            var draft =
                new MagicTask(
                    task.title(),
                    task.description(),
                    task.requiredTalent(),
                    task.timeWindow(),
                    status,
                    task.category());
            TaskPreparationPolicy.validateUpdate(
                task, draft, plan.executionRules(), assignments.findByMagicTaskId(id));
            if (status == MagicTaskStatus.COMPLETED) {
              TaskPreparationPolicy.requireCompletionSeason(plan.status());
            }
            if (status == MagicTaskStatus.COMPLETED) {
              emergency.requireAllowed(
                  plan,
                  new com.seasonplan.season.api.EmergencyRestrictions.Attempt(
                      com.seasonplan.season.api.EmergencyRestrictions.Operation.TASK_COMPLETE,
                      id,
                      task.category()),
                  Set.of(role),
                  actorId);
            }
            current.add(task);
            drafts.add(draft);
          }
          for (int i = 0; i < current.size(); i++) {
            MagicTask task = current.get(i);
            task.updateFrom(drafts.get(i));
            tasks.save(task, actorId);
            audit.appendForObject(
                planId,
                task.id().toString(),
                AuditAction.MAGIC_TASK_UPDATED,
                actorId,
                task.id().toString());
          }
          return List.copyOf(current);
        });
  }

  /** Assigns the fairy. */
  public FairyAssignment assignFairy(
      UUID taskId,
      String fairyId,
      String taskRole,
      String talent,
      AssignmentStatus status,
      ActorRole role,
      String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.ASSIGN_FAIRY);
    UUID planId = get(taskId).seasonPlanId();
    return transactions.execute(
        planId,
        () -> {
          MagicTask task = get(taskId);
          var plan = seasons.get(planId);
          TaskPreparationPolicy.requirePlanStatus(plan.status(), false);
          TaskPreparationPolicy.requireAssignmentMutable(task, plan.executionRules());
          assignments.lockParticipants(TaskPreparationPolicy.participantLocks(fairyId, status));
          boolean conflict =
              TaskPreparationPolicy.needsScheduleCheck(status)
                  && TaskPreparationPolicy.scheduleConflict(
                      taskId, task.timeWindow(), assignedTasks(fairyId));
          var assignment =
              TaskPreparationPolicy.assignment(
                  UUID.randomUUID(),
                  task,
                  fairyId,
                  taskRole,
                  talent,
                  status,
                  conflict,
                  clock.instant());
          ProvisionedParticipantEligibility.require(participants, fairyId, task);
          assignments.save(assignment, actorId);
          var entry =
              audit.appendForObject(
                  planId, assignment.id().toString(), AuditAction.FAIRY_ASSIGNED, actorId, fairyId);
          notices.proposed(planId, assignment, actorId, entry.createdAt());
          return assignment;
        });
  }

  /** Lists the tasks by season plan. */
  public List<MagicTask> listTasksBySeasonPlan(UUID id) {
    return tasks.findBySeasonPlanId(id);
  }

  /** Returns the magic task by ID. */
  public MagicTask get(UUID id) {
    return tasks
        .findById(id)
        .orElseThrow(() -> new NotFoundException("magic task not found: " + id));
  }

  /** Returns the assignments for task. */
  public List<FairyAssignment> assignmentsForTask(UUID id) {
    return assignments.findByMagicTaskId(id);
  }

  /** Validates the talent compatibility. */
  public boolean validateTalentCompatibility(MagicTask task, String talent) {
    return TaskPreparationPolicy.compatible(task, talent);
  }

  /** Validates the required roles. */
  public boolean validateRequiredRoles(MagicTask task) {
    return TaskPreparationPolicy.hasConfirmedAssignment(assignmentsForTask(task.id()));
  }

  private List<MagicTask> assignedTasks(String fairyId) {
    return assignments.findConfirmedByFairyId(fairyId).stream()
        .map(assignment -> get(assignment.magicTaskId()))
        .toList();
  }
}
