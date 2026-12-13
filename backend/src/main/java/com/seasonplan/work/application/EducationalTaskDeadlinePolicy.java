package com.seasonplan.work.application;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.shared.domain.ExecutionTime;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.TaskDeadlinePolicy;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.TaskDeadlineRules;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;

/** One notice in the final 24 hours, keyed by the persisted task end, not the polling time. */
public final class EducationalTaskDeadlinePolicy implements TaskDeadlinePolicy {
  private final FairyAssignmentRepository assignments;
  private final ParticipantAccountLink accounts;
  private final UserReferenceQueries users;
  private final ZoneId taskZone;

  /** The task zone must match the JVM-local zone used by the task JDBC adapter. */
  public EducationalTaskDeadlinePolicy(
      FairyAssignmentRepository assignments,
      ParticipantAccountLink accounts,
      UserReferenceQueries users,
      ZoneId taskZone) {
    this.assignments = assignments;
    this.accounts = accounts;
    this.users = users;
    this.taskZone = taskZone;
  }

  @Override
  public String version() {
    return "educational-task-deadline-v1";
  }

  @Override
  public Decision evaluate(TaskFacts subject, SeasonFacts season, Instant now) {
    // Match Timestamp.valueOf(LocalDateTime), including the repeated local hour at DST end.
    Instant deadline =
        ExecutionTime.canonical(
            subject.timeWindow().end().atZone(taskZone).withLaterOffsetAtOverlap().toInstant());
    String noticeKey = deadline.toString();
    if (TaskDeadlineRules.terminal(subject.status(), season.status()) || !now.isBefore(deadline)) {
      return new Decision(
          "system:task-deadline", noticeKey, Set.of(), "No advance notice due", now, true);
    }
    Instant noticeAt = deadline.minus(Duration.ofHours(24));
    if (now.isBefore(noticeAt)) {
      return new Decision(
          "system:task-deadline",
          noticeKey,
          Set.of(),
          "Waiting for deadline notice",
          noticeAt,
          false);
    }
    Set<String> recipients = new HashSet<>();
    recipients.add(ActorRole.TALENT_COORDINATOR.name());
    for (var assignment : assignments.findByMagicTaskId(subject.id())) {
      if (assignment.status() != AssignmentStatus.PROPOSED
          && assignment.status() != AssignmentStatus.CONFIRMED) {
        continue;
      }
      accounts
          .accountForParticipant(assignment.fairyId())
          .filter(account -> users.findActiveUser(account).isPresent())
          .ifPresent(account -> recipients.add(account.toString()));
    }
    return new Decision(
        "system:task-deadline",
        noticeKey,
        recipients,
        "Task " + subject.id() + " (" + subject.title() + ") is due at " + deadline,
        deadline,
        true);
  }
}
