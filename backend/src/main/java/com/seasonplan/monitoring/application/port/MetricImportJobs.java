package com.seasonplan.monitoring.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Scheduling and claim operations for metric import. */
public interface MetricImportJobs {
  /** Scheduled unit of work for metric import jobs. */
  record Job(
      UUID id,
      UUID planId,
      String source,
      String cursor,
      int pollSeconds,
      int batchLimit,
      UUID token,
      String policyVersion) {}

  /** Ensures the ID. */
  void ensure(UUID id, UUID plan, String source, int pollSeconds, int batchLimit, Instant now);

  /** Claims the metric import. */
  Optional<Job> claim(Instant now);

  /** Returns the job by ID. */
  Job get(UUID id);

  /** Rejects a missing or invalid claim. */
  void requireClaim(Job job, Instant now);

  /** Completes the metric import. */
  void complete(Job job, String nextCursor, String policyVersion, Instant now);

  /** Records failure for the metric import. */
  void fail(Job job, Instant now, String errorCode);
}
