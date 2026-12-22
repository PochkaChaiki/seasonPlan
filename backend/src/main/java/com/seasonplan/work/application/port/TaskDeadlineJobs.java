package com.seasonplan.work.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Persistence contract for scheduling and leasing task reminder jobs. */
public interface TaskDeadlineJobs {
  /** Claim for task deadline jobs. */
  record Claim(UUID subjectId, UUID planId, UUID token) {}

  /** Schedules eligible task deadline jobs that are not already tracked. */
  void seed(Instant now);

  /** Claims the task deadline. */
  Optional<Claim> claim(Instant now);

  /** Rejects a missing or invalid claim. */
  void requireClaim(Claim claim, Instant now);

  /** Completes the task deadline. */
  void complete(Claim claim, Instant nextRun, boolean finished, String receipt, Instant now);

  /** Records failure for the task deadline. */
  void fail(Claim claim, Instant now);
}
