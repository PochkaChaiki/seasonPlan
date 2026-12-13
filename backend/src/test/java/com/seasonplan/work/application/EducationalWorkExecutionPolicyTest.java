package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.seasonplan.identity.api.*;
import com.seasonplan.work.api.*;
import com.seasonplan.work.application.port.*;
import com.seasonplan.work.domain.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class EducationalWorkExecutionPolicyTest {
  private final ParticipantAccountLink accounts = mock(ParticipantAccountLink.class);
  private final FairyAssignmentRepository assignments = mock(FairyAssignmentRepository.class);
  private final EducationalWorkExecutionPolicy policy =
      new EducationalWorkExecutionPolicy(accounts, assignments);
  private final UUID user = UUID.randomUUID(), task = UUID.randomUUID();
  private final CurrentActor actor =
      new CurrentActor(user, "fairy", Set.of(ActorRole.FAIRY_PARTICIPANT));
  private final ExecutionRequest request =
      new ExecutionRequest(UUID.randomUUID(), task, ExecutionKind.START, null);

  @Test
  void confirmedLinkedParticipantCanRecordEveryKindOnlyForAssignedTask() {
    when(accounts.participantForAccount(user)).thenReturn(Optional.of("fairy-1"));
    when(assignments.findByMagicTaskId(task))
        .thenReturn(List.of(assignment("fairy-1", AssignmentStatus.CONFIRMED, Instant.now())));
    for (ExecutionKind kind : ExecutionKind.values())
      assertThatCode(
              () ->
                  policy.require(
                      actor, new ExecutionRequest(UUID.randomUUID(), task, kind, "result")))
          .doesNotThrowAnyException();
    assertThatThrownBy(
            () ->
                policy.require(
                    actor,
                    new ExecutionRequest(
                        UUID.randomUUID(), UUID.randomUUID(), ExecutionKind.START, null)))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void unlinkedWrongRoleProposedAndUnconfirmedAssignmentsAreDenied() {
    assertThatThrownBy(() -> policy.require(actor, request))
        .isInstanceOf(AccessDeniedForRoleException.class);
    when(accounts.participantForAccount(user)).thenReturn(Optional.of("fairy-1"));
    when(assignments.findByMagicTaskId(task))
        .thenReturn(List.of(assignment("fairy-1", AssignmentStatus.PROPOSED, null)));
    assertThatThrownBy(() -> policy.require(actor, request))
        .isInstanceOf(AccessDeniedForRoleException.class);
    when(assignments.findByMagicTaskId(task))
        .thenReturn(List.of(assignment("fairy-1", AssignmentStatus.CONFIRMED, null)));
    assertThatThrownBy(() -> policy.require(actor, request))
        .isInstanceOf(AccessDeniedForRoleException.class);
    when(assignments.findByMagicTaskId(task))
        .thenReturn(List.of(assignment("other", AssignmentStatus.CONFIRMED, Instant.now())));
    assertThatThrownBy(() -> policy.require(actor, request))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(
            () ->
                policy.require(
                    new CurrentActor(user, "fairy", Set.of(ActorRole.TALENT_COORDINATOR)), request))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  private FairyAssignment assignment(
      String participant, AssignmentStatus status, Instant confirmed) {
    return new FairyAssignment(
        UUID.randomUUID(), task, participant, "worker", "talent", status, confirmed);
  }
}
