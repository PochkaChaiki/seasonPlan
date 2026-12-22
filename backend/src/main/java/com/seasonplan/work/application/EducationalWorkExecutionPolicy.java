package com.seasonplan.work.application;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.WorkExecutionPolicy;
import com.seasonplan.work.domain.AssignmentStatus;

/** Deterministic work execution policy for the educational profile. */
public final class EducationalWorkExecutionPolicy implements WorkExecutionPolicy {
  private final ParticipantAccountLink accounts;
  private final FairyAssignmentRepository assignments;

  /** Creates an educational work execution policy from the supplied accounts and assignments. */
  public EducationalWorkExecutionPolicy(
      ParticipantAccountLink accounts, FairyAssignmentRepository assignments) {
    this.accounts = accounts;
    this.assignments = assignments;
  }

  /** Returns the version identifier for work execution. */
  public String version() {
    return "EDUCATIONAL_WORK_EXECUTION_V1";
  }

  /** Checks the actor and request before allowing the operation. */
  public void require(CurrentActor actor, ExecutionRequest request) {
    if (!actor.roles().contains(ActorRole.FAIRY_PARTICIPANT)) {
      throw denied();
    }
    String participant =
        accounts
            .participantForAccount(actor.userId())
            .orElseThrow(EducationalWorkExecutionPolicy::denied);
    if (assignments.findByMagicTaskId(request.taskId()).stream()
        .noneMatch(
            a ->
                participant.equals(a.fairyId())
                    && a.status() == AssignmentStatus.CONFIRMED
                    && a.confirmedAt() != null)) {
      throw denied();
    }
  }

  private static AccessDeniedForRoleException denied() {
    return new AccessDeniedForRoleException("confirmed linked participant assignment required");
  }
}
