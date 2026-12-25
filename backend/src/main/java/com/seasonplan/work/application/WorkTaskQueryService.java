package com.seasonplan.work.application;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.api.RequiredWorkFacts;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkQueries;
import com.seasonplan.work.api.WorkTaskQueries;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.TaskPageRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.MagicTaskStatus;
import com.seasonplan.work.domain.WorkCompletionRules;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Detached owner projection. Historical completion is the task status, not a fabricated new event.
 */
public final class WorkTaskQueryService implements WorkTaskQueries {
  private final WorkQueries work;
  private final SeasonQueries seasons;
  private final TaskPageRepository pages;
  private final SeasonBrowseQueries browse;
  private final ParticipantAccountLink accounts;
  private final UserReferenceQueries users;

  /** Creates a work task query service with its required collaborators. */
  public WorkTaskQueryService(
      WorkQueries work,
      SeasonQueries seasons,
      TaskPageRepository pages,
      SeasonBrowseQueries browse,
      ParticipantAccountLink accounts,
      UserReferenceQueries users) {
    this.work = work;
    this.seasons = seasons;
    this.pages = pages;
    this.browse = browse;
    this.accounts = accounts;
    this.users = users;
  }

  @Override
  public TaskFacts participantTask(UUID taskId, CurrentActor actor) {
    participantAssignments(taskId, actor);
    return work.get(taskId);
  }

  @Override
  public List<AssignmentFacts> participantAssignments(UUID taskId, CurrentActor actor) {
    String participant = participant(actor);
    var own =
        work.assignmentsForTask(taskId).stream()
            .filter(
                a -> participant.equals(a.fairyId()) && a.status() != AssignmentStatus.SUPERSEDED)
            .toList();
    if (own.isEmpty()) {
      throw participantDenied();
    }
    return own;
  }

  @Override
  public QueryPage<TaskFacts> participantPage(
      UUID planId,
      MagicTaskStatus status,
      String talent,
      String assignee,
      QueryPage.Request page,
      CurrentActor actor) {
    String participant = participant(actor);
    if (assignee != null && !participant.equals(assignee)) {
      throw participantDenied();
    }
    // The repository applies current-assignment scope before LIMIT/OFFSET and hasMore.
    browse.getSummary(planId);
    return page(planId, status, talent, participant, page);
  }

  private String participant(CurrentActor actor) {
    if (!actor.roles().contains(ActorRole.FAIRY_PARTICIPANT)
        || users.findActiveUser(actor.userId()).isEmpty()) {
      throw participantDenied();
    }
    return accounts
        .participantForAccount(actor.userId())
        .orElseThrow(WorkTaskQueryService::participantDenied);
  }

  private static AccessDeniedForRoleException participantDenied() {
    return new AccessDeniedForRoleException(
        "active linked participant with current assignment required");
  }

  /** Searches for the task facts by plan ID. */
  public List<TaskFacts> search(
      UUID planId,
      MagicTaskStatus status,
      String talent,
      String participantId,
      int limit,
      int offset) {
    if (limit < 1 || limit > 100 || offset < 0) {
      throw new DomainValidationException(
          Map.of("page", List.of("limit must be 1..100 and offset nonnegative")));
    }
    browse.getSummary(planId);
    return pages.legacySearch(planId, status, talent, participantId, limit, offset);
  }

  @Override
  public QueryPage<TaskFacts> page(
      UUID planId, MagicTaskStatus status, String talent, String assignee, QueryPage.Request page) {
    QueryPage.checkText("talent", talent, 120);
    QueryPage.checkText("assignee", assignee, 120);
    return pages.search(planId, status, talent, assignee, page);
  }

  @Override
  public QueryPage<TaskFacts> overdue(UUID planId, Instant asOf, QueryPage.Request page) {
    return pages.overdue(planId, asOf, page);
  }

  /** Returns the required work. */
  public List<RequiredWorkFacts> requiredWork(UUID planId) {
    var plan = seasons.get(planId);
    if (plan.executionRules() == null
        || !plan.executionRules().seasons().containsKey(plan.seasonType())) {
      throw new DomainValidationException(
          Map.of("executionRules", List.of("pinned seasonal requirements unavailable")));
    }
    return WorkCompletionRules.project(
        plan.executionRules().seasons().get(plan.seasonType()).categories(),
        work.tasksForPlan(planId));
  }
}
