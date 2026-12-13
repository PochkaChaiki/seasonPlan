package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EducationalTaskDeadlinePolicyTest {
  private final FairyAssignmentRepository assignments = mock(FairyAssignmentRepository.class);
  private final ParticipantAccountLink accounts = mock(ParticipantAccountLink.class);
  private final UserReferenceQueries users = mock(UserReferenceQueries.class);
  private final SeasonFacts season = mock(SeasonFacts.class);
  private final UUID taskId = UUID.randomUUID();
  private final Instant deadline = Instant.parse("2026-03-29T10:00:00Z");
  private final ZoneId zone = ZoneId.of("Europe/Berlin");
  private final EducationalTaskDeadlinePolicy policy =
      new EducationalTaskDeadlinePolicy(assignments, accounts, users, zone);

  @Test
  void waitsUntilExactlyTwentyFourHoursBeforeTheTaskEndUsingTheTaskZone() {
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    var before = policy.evaluate(task(MagicTaskStatus.READY), season, deadline.minusSeconds(86401));
    assertThat(policy.version()).isEqualTo("educational-task-deadline-v1");
    assertThat(before.recipients()).isEmpty();
    assertThat(before.finished()).isFalse();
    assertThat(before.nextRun()).isEqualTo(deadline.minusSeconds(86400));
    verifyNoInteractions(assignments, accounts, users);
    var due = policy.evaluate(task(MagicTaskStatus.READY), season, deadline.minusSeconds(86400));
    assertThat(due.recipients()).containsExactly("TALENT_COORDINATOR");
    assertThat(due.finished()).isTrue();
    assertThat(due.noticeKey()).isEqualTo(deadline.toString());
    assertThat(due.message()).contains(taskId.toString(), deadline.toString());
    assertThat(due.actorId()).isEqualTo("system:task-deadline");
  }

  @Test
  void latePollingBeforeTheDeadlineUsesTheSameKeyButOverdueTasksDoNotNotify() {
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    var first = policy.evaluate(task(MagicTaskStatus.READY), season, deadline.minusSeconds(86400));
    var late = policy.evaluate(task(MagicTaskStatus.READY), season, deadline.minusSeconds(1));
    assertThat(late.noticeKey()).isEqualTo(first.noticeKey());
    assertThat(late.recipients()).containsExactly("TALENT_COORDINATOR");
    for (Instant now : List.of(deadline, deadline.plusSeconds(1))) {
      var overdue = policy.evaluate(task(MagicTaskStatus.READY), season, now);
      assertThat(overdue.recipients()).isEmpty();
      assertThat(overdue.finished()).isTrue();
    }
  }

  @Test
  void targetsOnlyActiveTrustedAccountsForCurrentAssignmentsAndTheCoordinatorRole() {
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    UUID proposed = UUID.randomUUID();
    UUID confirmed = UUID.randomUUID();
    UUID disabled = UUID.randomUUID();
    when(assignments.findByMagicTaskId(taskId))
        .thenReturn(
            List.of(
                assignment("proposed", AssignmentStatus.PROPOSED),
                assignment("confirmed", AssignmentStatus.CONFIRMED),
                assignment("disabled", AssignmentStatus.CONFIRMED),
                assignment("unlinked", AssignmentStatus.PROPOSED),
                assignment("superseded", AssignmentStatus.SUPERSEDED)));
    when(accounts.accountForParticipant("proposed")).thenReturn(Optional.of(proposed));
    when(accounts.accountForParticipant("confirmed")).thenReturn(Optional.of(confirmed));
    when(accounts.accountForParticipant("disabled")).thenReturn(Optional.of(disabled));
    when(users.findActiveUser(proposed))
        .thenReturn(Optional.of(new UserReferenceQueries.UserReference(proposed, "Proposed")));
    when(users.findActiveUser(confirmed))
        .thenReturn(Optional.of(new UserReferenceQueries.UserReference(confirmed, "Confirmed")));
    var decision = policy.evaluate(task(MagicTaskStatus.READY), season, deadline.minusSeconds(30));
    assertThat(decision.recipients())
        .containsExactlyInAnyOrder("TALENT_COORDINATOR", proposed.toString(), confirmed.toString());
    verify(accounts, never()).accountForParticipant("superseded");
  }

  @Test
  void terminalTasksAndSeasonsNeverResolveRecipients() {
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    for (MagicTaskStatus status : List.of(MagicTaskStatus.COMPLETED, MagicTaskStatus.CANCELLED)) {
      var decision = policy.evaluate(task(status), season, deadline.minusSeconds(1));
      assertThat(decision.recipients()).isEmpty();
      assertThat(decision.finished()).isTrue();
    }
    for (SeasonPlanStatus status : List.of(SeasonPlanStatus.COMPLETED, SeasonPlanStatus.ARCHIVED)) {
      when(season.status()).thenReturn(status);
      assertThat(
              policy
                  .evaluate(task(MagicTaskStatus.READY), season, deadline.minusSeconds(1))
                  .recipients())
          .isEmpty();
    }
    verifyNoInteractions(assignments, accounts, users);
  }

  @Test
  void keysChangeOnlyWithTheCanonicalDeadlineNotTitleOrSubMicrosecondNoise() {
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    var original = task(MagicTaskStatus.READY);
    var noisy =
        new TaskFacts(
            taskId,
            original.seasonPlanId(),
            "renamed",
            "changed",
            "talent",
            new TimeWindow(
                original.timeWindow().start(), original.timeWindow().end().plusNanos(999)),
            MagicTaskStatus.READY,
            "category");
    var changed =
        new TaskFacts(
            taskId,
            original.seasonPlanId(),
            original.title(),
            "",
            "talent",
            new TimeWindow(original.timeWindow().start(), original.timeWindow().end().plusHours(1)),
            MagicTaskStatus.READY,
            "category");
    var first = policy.evaluate(original, season, deadline.minusSeconds(1));
    assertThat(policy.evaluate(noisy, season, deadline.minusSeconds(1)).noticeKey())
        .isEqualTo(first.noticeKey());
    assertThat(policy.evaluate(changed, season, deadline.minusSeconds(1)).noticeKey())
        .isNotEqualTo(first.noticeKey());
  }

  @Test
  void repeatedLocalHourUsesTheLaterOffsetLikeJdbcTimestampConversion() {
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    var end = LocalDateTime.parse("2026-10-25T02:30:00");
    var subject =
        new TaskFacts(
            taskId,
            UUID.randomUUID(),
            "Task",
            "",
            "talent",
            new TimeWindow(end.minusDays(2), end),
            MagicTaskStatus.READY,
            "category");
    Instant persistedEnd = Instant.parse("2026-10-25T01:30:00Z");
    var decision = policy.evaluate(subject, season, persistedEnd.minusSeconds(86401));
    assertThat(decision.nextRun()).isEqualTo(persistedEnd.minusSeconds(86400));
    assertThat(decision.noticeKey()).isEqualTo(persistedEnd.toString());
  }

  private TaskFacts task(MagicTaskStatus status) {
    var end = LocalDateTime.ofInstant(deadline, zone);
    return new TaskFacts(
        taskId,
        UUID.randomUUID(),
        "Task",
        "Description",
        "talent",
        new TimeWindow(end.minusDays(2), end),
        status,
        "category");
  }

  private FairyAssignment assignment(String participant, AssignmentStatus status) {
    return new FairyAssignment(UUID.randomUUID(), taskId, participant, "worker", "talent", status);
  }
}
