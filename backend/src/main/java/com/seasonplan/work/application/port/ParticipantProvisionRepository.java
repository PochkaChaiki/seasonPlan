package com.seasonplan.work.application.port;

import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProvisioning.EligibleAccount;
import java.time.Instant;
import java.util.UUID;

/** Persistence operations for participant provision records. */
public interface ParticipantProvisionRepository {
  /** Lists enabled and unbound participant accounts. */
  QueryPage<EligibleAccount> eligibleAccounts(QueryPage.Request page);

  /** Inserts the facts and rechecks eligibility under the registration transaction's locks. */
  void insert(
      ParticipantFacts facts, UUID accountId, String actorId, Instant time, String policyVersion);
}
