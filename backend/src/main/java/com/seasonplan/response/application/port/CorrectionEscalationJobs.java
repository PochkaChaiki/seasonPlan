package com.seasonplan.response.application.port;

import java.time.Instant;
import java.util.*;

public interface CorrectionEscalationJobs {
  record Claim(UUID subjectId, UUID planId, UUID token) {}

  void seed(Instant now);

  Optional<Claim> claim(Instant now);

  void requireClaim(Claim claim, Instant now);

  void complete(Claim claim, Instant nextRun, boolean finished, String receipt, Instant now);

  void fail(Claim claim, Instant now);
}
