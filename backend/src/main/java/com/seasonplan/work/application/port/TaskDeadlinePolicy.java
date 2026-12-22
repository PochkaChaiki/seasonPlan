package com.seasonplan.work.application.port;

import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.work.api.TaskFacts;
import java.time.Instant;
import java.util.Set;

/** Approved timing/recipients and constrained system actor. No educational cadence is a default. */
public interface TaskDeadlinePolicy {
  /** Outcome and supporting details of the task deadline policy check. */
  record Decision(
      String actorId,
      String noticeKey,
      Set<String> recipients,
      String message,
      Instant nextRun,
      boolean finished) {
    public Decision {
      if (actorId == null
          || actorId.isBlank()
          || noticeKey == null
          || noticeKey.isBlank()
          || message == null
          || nextRun == null) {
        throw new IllegalArgumentException("deadline evidence required");
      }
      recipients = Set.copyOf(recipients);
    }
  }

  /** Returns the version identifier for task deadline. */
  String version();

  /** Evaluates the supplied facts for task deadline. */
  Decision evaluate(TaskFacts subject, SeasonFacts season, Instant now);
}
