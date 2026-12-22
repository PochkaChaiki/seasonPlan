package com.seasonplan.work.domain;

import com.seasonplan.season.domain.SeasonPlanStatus;
import java.time.Instant;
import java.util.Set;

/** Freeze terminal work; timing/recipients for live work remain approved policy decisions. */
public final class TaskDeadlineRules {
  private TaskDeadlineRules() {}

  /** Reports whether the task deadline is terminal. */
  public static boolean terminal(MagicTaskStatus status, SeasonPlanStatus season) {
    return Set.of(MagicTaskStatus.COMPLETED, MagicTaskStatus.CANCELLED).contains(status)
        || Set.of(SeasonPlanStatus.COMPLETED, SeasonPlanStatus.ARCHIVED).contains(season);
  }

  /** Checks the next run before allowing the operation. */
  public static void requireNextRun(boolean finished, Instant nextRun, Instant now) {
    if (nextRun == null || (!finished && !nextRun.isAfter(now))) {
      throw new IllegalArgumentException("next evaluation must be in future");
    }
  }
}
