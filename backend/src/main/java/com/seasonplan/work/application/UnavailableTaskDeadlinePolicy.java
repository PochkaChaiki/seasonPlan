package com.seasonplan.work.application;

import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.application.port.TaskDeadlinePolicy;
import java.time.Instant;

/** Fail-closed fallback when task deadline policy is not configured. */
public final class UnavailableTaskDeadlinePolicy implements TaskDeadlinePolicy {
  /** Returns the version identifier for task deadline. */
  public String version() {
    throw new IllegalStateException("TaskDeadline policy unavailable");
  }

  /** Evaluates the supplied facts for task deadline. */
  public Decision evaluate(TaskFacts subject, SeasonFacts season, Instant now) {
    throw new IllegalStateException("TaskDeadline policy unavailable");
  }
}
