package com.seasonplan.work.application;

import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.application.port.TaskDeadlinePolicy;
import java.time.Instant;

public final class UnavailableTaskDeadlinePolicy implements TaskDeadlinePolicy {
  public String version() {
    throw new IllegalStateException("TaskDeadline policy unavailable");
  }

  public Decision evaluate(TaskFacts subject, SeasonFacts season, Instant now) {
    throw new IllegalStateException("TaskDeadline policy unavailable");
  }
}
