package com.seasonplan.work.application;
import com.seasonplan.work.api.*;
import com.seasonplan.work.domain.*;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.application.port.TaskPageRepository;
import java.time.Instant;
import java.util.*;
/** Detached owner projection. Historical completion is the task status, not a fabricated new event. */
public final class WorkTaskQueryService implements WorkTaskQueries {
    private final WorkQueries work;
    private final SeasonQueries seasons;
    private final TaskPageRepository pages;
    private final SeasonBrowseQueries browse;
    public WorkTaskQueryService(WorkQueries work, SeasonQueries seasons, TaskPageRepository pages, SeasonBrowseQueries browse) {
        this.work = work; this.seasons = seasons; this.pages = pages; this.browse = browse;
    }
    public List<TaskFacts> search(UUID planId, MagicTaskStatus status, String talent, String participantId, int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw new DomainValidationException(Map.of("page", List.of("limit must be 1..100 and offset nonnegative")));
        browse.getSummary(planId);
        return pages.legacySearch(planId, status, talent, participantId, limit, offset);
    }
    @Override public QueryPage<TaskFacts> page(UUID planId, MagicTaskStatus status, String talent, String assignee, QueryPage.Request page) {
        QueryPage.checkText("talent", talent, 120);
        QueryPage.checkText("assignee", assignee, 120);
        return pages.search(planId, status, talent, assignee, page);
    }
    @Override public QueryPage<TaskFacts> overdue(UUID planId, Instant asOf, QueryPage.Request page) {
        return pages.overdue(planId, asOf, page);
    }
    public List<RequiredWorkFacts> requiredWork(UUID planId) {
        var plan = seasons.get(planId);
        if (plan.executionRules() == null || !plan.executionRules().seasons().containsKey(plan.seasonType())) throw new DomainValidationException(Map.of("executionRules", List.of("pinned seasonal requirements unavailable")));
        return WorkCompletionRules.project(plan.executionRules().seasons().get(plan.seasonType()).categories(), work.tasksForPlan(planId));
    }
}
