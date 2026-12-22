package com.seasonplan.season.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.OperationalSeasonControl.Command;
import com.seasonplan.season.api.OperationalSeasonControl.Decision;
import com.seasonplan.season.api.OperationalSeasonControl.Evidence;
import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.Optional;

/**
 * Owner authorization and business decision, including the age/scope of any stabilization relied
 * on.
 */
@FunctionalInterface
public interface OperationalSeasonPolicy {
  /** Returns the decide. */
  Decision decide(
      Command command,
      SeasonFacts season,
      Evidence evidence,
      CurrentActor actor,
      Instant now,
      Optional<Receipt> stabilization);
}
