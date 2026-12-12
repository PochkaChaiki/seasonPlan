package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.UserReferenceQueries;
import org.springframework.security.access.AccessDeniedException;
import com.seasonplan.season.api.SeasonBrowseQueries;
import org.springframework.stereotype.Component;
import java.util.UUID;

@Component
public final class PlanReadAccess {
    private final CurrentActorProvider actors;
    private final SeasonBrowseQueries seasons;
    private final UserReferenceQueries users;
    public PlanReadAccess(CurrentActorProvider actors, SeasonBrowseQueries seasons, UserReferenceQueries users) { this.actors = actors; this.seasons = seasons; this.users = users; }
    CurrentActor activeActor() {
        var actor = actors.currentActor();
        if (users.findActiveUser(actor.userId()).isEmpty()) throw new AccessDeniedException("active account is required");
        return actor;
    }
    void require(UUID id, PlanReadPolicy.Capability capability) {
        var actor = activeActor();
        var plan = seasons.getSummary(id);
        PlanReadPolicy.require(actor, plan.createdBy(), plan.status(), capability);
    }
}
