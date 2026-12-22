package com.seasonplan.ritual.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.ritual.domain.RitualSession;
import java.util.Objects;
import java.util.UUID;

/** Owner commands; HTTP acceptance does not establish successful seasonal launch. */
public interface RitualCommands {
  /** Supported values for launch outcome. */
  enum LaunchOutcome {
    STARTED
  }

  /** Start for ritual commands. */
  record Start(UUID operationId, UUID planId) {
    public Start {
      Objects.requireNonNull(operationId);
      Objects.requireNonNull(planId);
    }
  }

  /** Started for ritual commands. */
  record Started(
      Start request,
      String actorId,
      long approvedRevision,
      String sanctionId,
      String policyVersion,
      LaunchOutcome launchOutcome,
      RitualSession session) {
    public Started {
      Objects.requireNonNull(request);
      Objects.requireNonNull(session);
      Objects.requireNonNull(launchOutcome);
      if (actorId == null
          || actorId.isBlank()
          || sanctionId == null
          || sanctionId.isBlank()
          || policyVersion == null
          || policyVersion.isBlank()
          || approvedRevision < 0
          || !session.seasonPlanId().equals(request.planId())
          || !session.starter().equals(actorId)) {
        throw new IllegalArgumentException("valid launch evidence required");
      }
    }
  }

  /** Protocol event for ritual commands. */
  record ProtocolEvent(UUID sessionId, String type, String payload) {
    public ProtocolEvent {
      Objects.requireNonNull(sessionId);
      Objects.requireNonNull(type);
      Objects.requireNonNull(payload);
    }
  }

  /** Finish for ritual commands. */
  record Finish(UUID sessionId, String failureCode, String failureMessage) {
    public Finish {
      Objects.requireNonNull(sessionId);
    }
  }

  /** Starts the ritual. */
  Started start(Start request, CurrentActor actor);

  /** Appends a protocol event to the ritual attempt. */
  RitualSession event(ProtocolEvent request, CurrentActor actor);

  /** Finishes the ritual. */
  RitualSession finish(Finish request, CurrentActor actor);
}
