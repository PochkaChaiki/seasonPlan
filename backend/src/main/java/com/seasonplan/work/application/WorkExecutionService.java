package com.seasonplan.work.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.EmergencyRestrictions;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.ExecutionTime;
import com.seasonplan.work.api.ExecutionFacts;
import com.seasonplan.work.api.ExecutionKind;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.api.WorkExecution;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.application.port.WorkExecutionPolicy;
import com.seasonplan.work.application.port.WorkExecutionRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.MagicTaskStatus;
import com.seasonplan.work.domain.TaskPreparationPolicy;
import com.seasonplan.work.domain.WorkExecutionRules;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Coordinates work execution operations. */
public final class WorkExecutionService implements WorkExecution {
  private final MagicTaskRepository tasks;
  private final FairyAssignmentRepository assignments;
  private final WorkExecutionRepository events;
  private final SeasonQueries seasons;
  private final AuditTrail audit;
  private final CommandTransaction transactions;
  private final Clock clock;
  private final WorkExecutionPolicy policy;
  private final EmergencyRestrictions emergency;

  /** Creates a work execution service with its required collaborators. */
  public WorkExecutionService(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      WorkExecutionRepository events,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      WorkExecutionPolicy policy) {
    this(
        tasks,
        assignments,
        events,
        seasons,
        audit,
        transactions,
        clock,
        policy,
        com.seasonplan.season.api.EmergencyRestrictions.unconfigured());
  }

  /** Creates a work execution service with its required collaborators. */
  public WorkExecutionService(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      WorkExecutionRepository events,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      WorkExecutionPolicy policy,
      EmergencyRestrictions emergency) {
    this.emergency = emergency;
    this.tasks = tasks;
    this.assignments = assignments;
    this.events = events;
    this.seasons = seasons;
    this.audit = audit;
    this.transactions = transactions;
    this.clock = clock;
    this.policy = policy;
  }

  /** Records the work execution. */
  public ExecutionFacts record(ExecutionRequest request, CurrentActor actor) {
    UUID planId = task(request.taskId()).seasonPlanId();
    return transactions.execute(
        planId,
        () -> {
          policy.require(actor, request);
          var prior = events.find(request.operationId());
          if (prior.isPresent()) {
            WorkExecutionRules.requireReplay(prior.get(), request, actor.userId().toString());
            return prior.get();
          }
          var task = task(request.taskId());
          var plan = seasons.get(planId);
          TaskPreparationPolicy.requirePlanStatus(plan.status(), false);
          TaskPreparationPolicy.requireAssignmentMutable(task, plan.executionRules());
          var attached = assignments.findByMagicTaskId(task.id());
          WorkExecutionRules.requireEvent(request, events.history(task.id()));
          if (request.kind() == ExecutionKind.START || request.kind() == ExecutionKind.COMPLETE) {
            var operation =
                request.kind() == ExecutionKind.START
                    ? EmergencyRestrictions.Operation.TASK_START
                    : EmergencyRestrictions.Operation.TASK_COMPLETE;
            emergency.requireAllowed(
                plan,
                new EmergencyRestrictions.Attempt(operation, task.id(), task.category()),
                actor.roles(),
                actor.userId().toString());
          }
          if (request.kind() == ExecutionKind.COMPLETE) {
            TaskPreparationPolicy.requireCompletionSeason(plan.status());
            var completed =
                new MagicTask(
                    task.title(),
                    task.description(),
                    task.requiredTalent(),
                    task.timeWindow(),
                    MagicTaskStatus.COMPLETED,
                    task.category());
            TaskPreparationPolicy.validateUpdate(task, completed, plan.executionRules(), attached);
            task.updateFrom(completed);
            tasks.save(task, actor.userId().toString());
          }
          var fact =
              new ExecutionFacts(
                  request,
                  actor.userId().toString(),
                  ExecutionTime.canonical(clock.instant()),
                  "AUTHENTICATED_COMMAND_V1",
                  policy.version(),
                  attached.stream()
                      .filter(a -> a.status() == AssignmentStatus.CONFIRMED)
                      .sorted(Comparator.comparing(FairyAssignment::id))
                      .map(WorkFactMapper::assignment)
                      .toList());
          events.insert(fact);
          audit.appendForObject(
              planId,
              request.taskId().toString(),
              AuditAction.MAGIC_TASK_EXECUTION_RECORDED,
              actor.userId().toString(),
              request.operationId().toString());
          return fact;
        });
  }

  /** Returns the history for work execution. */
  public List<ExecutionFacts> history(UUID taskId) {
    task(taskId);
    return List.copyOf(events.history(taskId));
  }

  private MagicTask task(UUID id) {
    return tasks
        .findById(id)
        .orElseThrow(() -> new NotFoundException("magic task not found: " + id));
  }
}
