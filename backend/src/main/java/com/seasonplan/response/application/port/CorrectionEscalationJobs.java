package com.seasonplan.response.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Persistence contract for leasing and completing correction jobs. */
public interface CorrectionEscalationJobs {
  /** Claim for correction escalation jobs. */
  record Claim(UUID subjectId, UUID planId, UUID token) {}

  /** Schedules eligible correction escalation jobs that are not already tracked. */
  void seed(Instant now);

  /** Claims the correction escalation. */
  Optional<Claim> claim(Instant now);

  /** Rejects a missing or invalid claim. */
  void requireClaim(Claim claim, Instant now);

  /** Completes the correction escalation. */
  void complete(Claim claim, Instant nextRun, boolean finished, String receipt, Instant now);

  /** Records failure for the correction escalation. */
  void fail(Claim claim, Instant now);
}
