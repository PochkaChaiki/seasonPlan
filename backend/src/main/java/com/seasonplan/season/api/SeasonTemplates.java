package com.seasonplan.season.api;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.season.domain.MaterialParameters;
import java.util.List;
import java.util.UUID;

/** Capability boundary for season templates. */
public interface SeasonTemplates {
  /** Copies the draft. */
  SeasonFacts copyDraft(UUID archivedId, ActorRole role, String actorId);

  /** Suggests the templates. */
  Suggestions suggestTemplates(SeasonDraft proposal, ActorRole role, String actorId);

  /** Candidate for season templates. */
  record Candidate(UUID archivedPlanId, MaterialParameters parameters) {}

  /** Suggestions for season templates. */
  record Suggestions(String policyVersion, List<Candidate> candidates) {
    public Suggestions {
      candidates = List.copyOf(candidates);
    }
  }
}
