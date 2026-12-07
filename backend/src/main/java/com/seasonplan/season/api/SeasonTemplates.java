package com.seasonplan.season.api;

import com.seasonplan.season.domain.MaterialParameters;
import com.seasonplan.identity.api.ActorRole;
import java.util.List;
import java.util.UUID;

public interface SeasonTemplates {
    SeasonFacts copyDraft(UUID archivedId, ActorRole role, String actorId);
    Suggestions suggestTemplates(SeasonDraft proposal, ActorRole role, String actorId);
    record Candidate(UUID archivedPlanId, MaterialParameters parameters) { }
    record Suggestions(String policyVersion, List<Candidate> candidates) {
        public Suggestions { candidates = List.copyOf(candidates); }
    }
}
