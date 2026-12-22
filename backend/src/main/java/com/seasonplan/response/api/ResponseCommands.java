package com.seasonplan.response.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.shared.domain.ExecutionTime;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Manual owner commands and append-only operational history. No season status setter. */
public interface ResponseCommands {
  /** Allowed kind values for response commands. */
  enum Kind {
    REGISTER,
    CLASSIFY,
    UPDATE_DETAILS,
    CREATE_CORRECTION,
    PROGRESS,
    RESOLVE,
    REOPEN
  }

  /** Command for response commands. */
  record Command(
      UUID operationId,
      UUID planId,
      Kind kind,
      UUID incidentId,
      UUID actionId,
      MagicIncident.Type type,
      MagicIncident.Severity severity,
      String cause,
      String consequences,
      String description,
      String owner,
      Instant deadline,
      CorrectionAction.Status progress,
      String reason) {
    public Command {
      Objects.requireNonNull(operationId);
      Objects.requireNonNull(planId);
      Objects.requireNonNull(kind);
      switch (kind) {
        case REGISTER -> {
          Objects.requireNonNull(type);
          text(cause);
          text(consequences);
        }
        case CLASSIFY -> {
          Objects.requireNonNull(incidentId);
          Objects.requireNonNull(severity);
          text(reason);
        }
        case UPDATE_DETAILS -> {
          Objects.requireNonNull(incidentId);
          text(cause);
          text(consequences);
        }
        case CREATE_CORRECTION -> {
          text(description);
          text(owner);
          deadline = ExecutionTime.canonical(Objects.requireNonNull(deadline));
        }
        case PROGRESS -> {
          Objects.requireNonNull(actionId);
          Objects.requireNonNull(progress);
          text(reason);
        }
        case RESOLVE, REOPEN -> {
          Objects.requireNonNull(incidentId);
          text(reason);
        }
        default -> {}
      }
    }

    private static void text(String s) {
      if (s == null || s.isBlank()) {
        throw new IllegalArgumentException("response command details required");
      }
    }
  }

  /** Change for response commands. */
  record Change(
      Command command,
      String actorId,
      Instant recordedAt,
      String policyVersion,
      MagicIncident incident,
      CorrectionAction correction) {
    public Change {
      Objects.requireNonNull(command);
      Objects.requireNonNull(actorId);
      recordedAt = ExecutionTime.canonical(Objects.requireNonNull(recordedAt));
      if (policyVersion == null || policyVersion.isBlank()) {
        throw new IllegalArgumentException("response policy version required");
      }
    }
  }

  /** Executes the supplied response operation. */
  Change execute(Command command, CurrentActor actor);

  /** Returns the history for response. */
  List<Change> history(UUID planId);

  /** Returns the incidents. */
  List<MagicIncident> incidents(UUID planId);

  /** Returns the corrections. */
  List<CorrectionAction> corrections(UUID planId);
}
