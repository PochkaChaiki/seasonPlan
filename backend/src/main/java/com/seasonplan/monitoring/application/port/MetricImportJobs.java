package com.seasonplan.monitoring.application.port;

import java.time.Instant;
import java.util.*;

public interface MetricImportJobs {
  record Job(
      UUID id,
      UUID planId,
      String source,
      String cursor,
      int pollSeconds,
      int batchLimit,
      UUID token,
      String policyVersion) {}

  void ensure(UUID id, UUID plan, String source, int pollSeconds, int batchLimit, Instant now);

  Optional<Job> claim(Instant now);

  Job get(UUID id);

  void requireClaim(Job job, Instant now);

  void complete(Job job, String nextCursor, String policyVersion, Instant now);

  void fail(Job job, Instant now, String errorCode);
}
