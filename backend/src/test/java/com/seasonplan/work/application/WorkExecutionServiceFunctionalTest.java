package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.ExecutionKind;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.WorkExecutionRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WorkExecutionServiceFunctionalTest {
  private final UUID planId = UUID.randomUUID();
  private final UUID taskId = UUID.randomUUID();
  private final UUID user = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-03-01T10:00:00Z");
  private final MagicTaskRepository tasks = mock(MagicTaskRepository.class);
  private final FairyAssignmentRepository assignments = mock(FairyAssignmentRepository.class);
  private final ParticipantAccountLink accounts = mock(ParticipantAccountLink.class);
  private final WorkExecutionRepository events = mock(WorkExecutionRepository.class);
  private final SeasonQueries seasons = mock(SeasonQueries.class);
  private final SeasonFacts season = mock(SeasonFacts.class);
  private final ExecutionRuleSnapshot rules = mock(ExecutionRuleSnapshot.class);
  private final AuditTrail audit = mock(AuditTrail.class);
  private final CurrentActor actor =
      new CurrentActor(user, "fairy", Set.of(ActorRole.FAIRY_PARTICIPANT));
  private MagicTask task;
  private WorkExecutionService service;

  @BeforeEach
  void setup() {
    task =
        new MagicTask(
            "task",
            "description",
            "talent",
            new TimeWindow(
                LocalDateTime.ofInstant(now, ZoneOffset.UTC),
                LocalDateTime.ofInstant(now.plusSeconds(3600), ZoneOffset.UTC)),
            MagicTaskStatus.READY,
            "category");
    task.setId(taskId);
    task.setSeasonPlanId(planId);
    when(tasks.findById(taskId)).thenReturn(Optional.of(task));
    when(accounts.participantForAccount(user)).thenReturn(Optional.of("fairy"));
    when(assignments.findByMagicTaskId(taskId))
        .thenReturn(
            List.of(
                new FairyAssignment(
                    UUID.randomUUID(),
                    taskId,
                    "fairy",
                    "worker",
                    "talent",
                    AssignmentStatus.CONFIRMED,
                    now)));
    when(seasons.get(planId)).thenReturn(season);
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    when(season.executionRules()).thenReturn(rules);
    when(rules.seasons())
        .thenReturn(
            Map.of(
                "SPRING",
                new ExecutionRuleSnapshot.SeasonRequirements(
                    Set.of("category"), Set.of("worker"))));
    CommandTransaction tx =
        new CommandTransaction() {
          public <T> T execute(UUID id, Supplier<T> command) {
            return command.get();
          }

          public <T> T create(Supplier<T> command) {
            return command.get();
          }
        };
    service =
        new WorkExecutionService(
            tasks,
            assignments,
            events,
            seasons,
            audit,
            tx,
            Clock.fixed(now, ZoneOffset.UTC),
            new EducationalWorkExecutionPolicy(accounts, assignments));
  }

  @Test
  void recordsAndAuditsStartResultAndCompletionAndReplaysWithoutSideEffects() {
    for (ExecutionKind kind : ExecutionKind.values()) {
      var request =
          new ExecutionRequest(
              UUID.randomUUID(), taskId, kind, kind == ExecutionKind.RESULT ? "done" : null);
      var fact = service.record(request, actor);
      assertThat(fact.actorId()).isEqualTo(user.toString());
      when(events.find(request.operationId())).thenReturn(Optional.of(fact));
      assertThat(service.record(request, actor)).isEqualTo(fact);
      assertThatThrownBy(
              () ->
                  service.record(
                      new ExecutionRequest(request.operationId(), taskId, kind, "changed"), actor))
          .isInstanceOf(DomainValidationException.class);
    }
    assertThat(task.status()).isEqualTo(MagicTaskStatus.COMPLETED);
    verify(events, times(3)).insert(any());
    verify(audit, times(3))
        .appendForObject(
            eq(planId),
            eq(taskId.toString()),
            eq(AuditAction.MAGIC_TASK_EXECUTION_RECORDED),
            eq(user.toString()),
            anyString());
    verify(tasks, times(1)).save(eq(task), eq(user.toString()));
  }

  @Test
  void revokedAssignmentCannotReplayEarlierFact() {
    var request = new ExecutionRequest(UUID.randomUUID(), taskId, ExecutionKind.START, null);
    var fact = service.record(request, actor);
    when(events.find(request.operationId())).thenReturn(Optional.of(fact));
    when(assignments.findByMagicTaskId(taskId)).thenReturn(List.of());
    assertThatThrownBy(() -> service.record(request, actor))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verify(events, times(1)).insert(any());
  }

  @Test
  void completionOutsideActiveAndUnassignedActorHaveNoSideEffects() {
    when(season.status()).thenReturn(SeasonPlanStatus.RITUAL_READY);
    var complete = new ExecutionRequest(UUID.randomUUID(), taskId, ExecutionKind.COMPLETE, null);
    assertThatThrownBy(() -> service.record(complete, actor))
        .isInstanceOf(DomainValidationException.class);
    when(accounts.participantForAccount(user)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.record(complete, actor))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThat(task.status()).isEqualTo(MagicTaskStatus.READY);
    verify(events, never()).insert(any());
    verifyNoInteractions(audit);
  }
}
