package com.seasonplan.work.application.port;

import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.work.api.TaskFacts;
import java.time.Instant;
import java.util.*;

/** Approved timing/recipients and constrained system actor. No educational cadence is a default. */
public interface TaskDeadlinePolicy {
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
          || nextRun == null) throw new IllegalArgumentException("deadline evidence required");
      recipients = Set.copyOf(recipients);
    }
  }

  String version();

  Decision evaluate(TaskFacts subject, SeasonFacts season, Instant now);
}
