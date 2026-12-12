package com.seasonplan.season.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.domain.MaterialRevision;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.application.QueryPage;

import java.time.Instant;
import java.util.UUID;

/** Lightweight read facts; details and edit snapshots remain in SeasonPlanning. */
public interface SeasonBrowseQueries {
    record Summary(UUID id, String seasonType, SeasonPlanStatus status, String createdBy, String updatedBy,
                   Instant createdAt, Instant updatedAt, long materialRevision) { }

    record Filter(SeasonPlanStatus status, String territory, String user, String q) {
        public Filter {
            QueryPage.checkText("territory", territory, 160);
            QueryPage.checkText("user", user, 120);
            QueryPage.checkText("q", q, 80);
            territory = territory == null ? null : territory.trim();
            user = user == null ? null : user.trim();
            q = q == null ? null : q.trim();
        }
    }

    Summary getSummary(UUID id);
    QueryPage<Summary> search(Filter filter, CurrentActor actor, QueryPage.Request page);
    QueryPage<MaterialRevision> materialHistory(UUID id, CurrentActor actor, QueryPage.Request page);
}
