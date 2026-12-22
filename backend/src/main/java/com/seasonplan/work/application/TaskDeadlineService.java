package com.seasonplan.work.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.application.port.TaskDeadlineJobs;
import com.seasonplan.work.application.port.TaskDeadlinePolicy;
import java.time.Clock;
import java.util.Set;

/** Coordinates task deadline operations. */
public final class TaskDeadlineService {
  private final TaskDeadlineJobs jobs;
  private final MagicTaskRepository subjects;
  private final SeasonQueries seasons;
  private final CommandTransaction tx;
  private final NotificationOutbox outbox;
  private final AuditTrail audit;
  private final TaskDeadlinePolicy policy;
  private final Clock clock;

  /** Creates a task deadline service with its required collaborators. */
  public TaskDeadlineService(
      TaskDeadlineJobs jobs,
      MagicTaskRepository subjects,
      SeasonQueries seasons,
      CommandTransaction tx,
      NotificationOutbox outbox,
      AuditTrail audit,
      TaskDeadlinePolicy policy,
      Clock clock) {
    this.jobs = jobs;
    this.subjects = subjects;
    this.seasons = seasons;
    this.tx = tx;
    this.outbox = outbox;
    this.audit = audit;
    this.policy = policy;
    this.clock = clock;
  }

  /** Schedules eligible task deadline jobs that are not already tracked. */
  public void seed() {
    jobs.seed(clock.instant());
  }

  /** Processes one eligible task deadline item, if available. */
  public boolean runOne() {
    var candidate = jobs.claim(clock.instant());
    if (candidate.isEmpty()) {
      return false;
    }
    var claim = candidate.get();
    try {
      tx.execute(
          claim.planId(),
          () -> {
            jobs.requireClaim(claim, clock.instant());
            var task = subjects.findById(claim.subjectId()).orElseThrow();
            var subject =
                new com.seasonplan.work.api.TaskFacts(
                    task.id(),
                    task.seasonPlanId(),
                    task.title(),
                    task.description(),
                    task.requiredTalent(),
                    task.timeWindow(),
                    task.status(),
                    task.category());
            var season = seasons.get(claim.planId());
            boolean terminal =
                com.seasonplan.work.domain.TaskDeadlineRules.terminal(
                    subject.status(), season.status());
            if (terminal) {
              jobs.complete(
                  claim,
                  clock.instant(),
                  true,
                  "terminal-no-notification observed=" + subject,
                  clock.instant());
              return null;
            }
            String version = policy.version();
            if (version == null || version.isBlank()) {
              throw new IllegalStateException("policy version required");
            }
            var decision = policy.evaluate(subject, season, clock.instant());
            com.seasonplan.work.domain.TaskDeadlineRules.requireNextRun(
                decision.finished(), decision.nextRun(), clock.instant());
            String key =
                "TaskDeadline:" + claim.subjectId() + ":" + version + ":" + decision.noticeKey();
            if (!decision.recipients().isEmpty()) {
              outbox.enqueue(
                  new NotificationOutbox.Event(
                      key,
                      claim.planId(),
                      "TASK_DEADLINE_EVALUATED",
                      decision.recipients(),
                      Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
                      decision.message(),
                      clock.instant()));
            }
            String receipt =
                "subject="
                    + claim.subjectId()
                    + " policy="
                    + version
                    + " actor="
                    + decision.actorId()
                    + " notice="
                    + key
                    + " next="
                    + decision.nextRun()
                    + " finished="
                    + decision.finished()
                    + " observed="
                    + subject;
            audit.appendForObject(
                claim.planId(),
                claim.subjectId().toString(),
                AuditAction.TASK_DEADLINE_EVALUATED,
                decision.actorId(),
                receipt);
            jobs.complete(claim, decision.nextRun(), decision.finished(), receipt, clock.instant());
            return null;
          });
    } catch (RuntimeException ex) {
      jobs.fail(claim, clock.instant());
    }
    return true;
  }
}
