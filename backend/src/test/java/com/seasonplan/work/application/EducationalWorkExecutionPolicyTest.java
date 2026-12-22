package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.api.ExecutionKind;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EducationalWorkExecutionPolicyTest {
  private final ParticipantAccountLink accounts = mock(ParticipantAccountLink.class);
  private final FairyAssignmentRepository assignments = mock(FairyAssignmentRepository.class);
  private final EducationalWorkExecutionPolicy policy =
      new EducationalWorkExecutionPolicy(accounts, assignments);
  private final UUID user = UUID.randomUUID();
  private final UUID task = UUID.randomUUID();
  private final CurrentActor actor =
      new CurrentActor(user, "fairy", Set.of(ActorRole.FAIRY_PARTICIPANT));
  private final ExecutionRequest request =
      new ExecutionRequest(UUID.randomUUID(), task, ExecutionKind.START, null);

  @Test
  void confirmedLinkedParticipantCanRecordEveryKindOnlyForAssignedTask() {
    when(accounts.participantForAccount(user)).thenReturn(Optional.of("fairy-1"));
    when(assignments.findByMagicTaskId(task))
        .thenReturn(List.of(assignment("fairy-1", AssignmentStatus.CONFIRMED, Instant.now())));
    for (ExecutionKind kind : ExecutionKind.values()) {
      assertThatCode(
              () ->
                  policy.require(
                      actor, new ExecutionRequest(UUID.randomUUID(), task, kind, "result")))
          .doesNotThrowAnyException();
    }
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
