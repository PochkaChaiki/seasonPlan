package com.seasonplan.season.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reference.api.ReferenceData.Receipt;
import com.seasonplan.season.api.SeasonFacts;

/** Separate approved authority for appending calendar evidence without changing approval. */
public interface CalendarRenewalPolicy {
  /** Returns the version identifier for calendar renewal. */
  String version();

  /** Checks the authorized before allowing the operation. */
  void requireAuthorized(SeasonFacts plan, Receipt current, CurrentActor actor);

  /** Checks the replacement before allowing the operation. */
  void requireReplacement(
      SeasonFacts plan, Receipt current, Receipt replacement, CurrentActor actor);
}
