package com.seasonplan.season.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reference.api.ReferenceData.Receipt;
import com.seasonplan.season.api.SeasonFacts;

/** Separate approved authority for appending calendar evidence without changing approval. */
public interface CalendarRenewalPolicy {
  String version();

  void requireAuthorized(SeasonFacts plan, Receipt current, CurrentActor actor);

  void requireReplacement(
      SeasonFacts plan, Receipt current, Receipt replacement, CurrentActor actor);
}
