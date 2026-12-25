package com.seasonplan.work.application;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.WorkDiscovery;
import com.seasonplan.work.application.port.OpenTaskPageRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.domain.TaskPreparationPolicy;
import java.util.UUID;

/** Authorizes work discovery before querying its scoped projections. */
public final class WorkDiscoveryService implements WorkDiscovery {
  private final UserReferenceQueries users;
  private final ParticipantAccountLink accounts;
  private final OpenTaskPageRepository tasks;
  private final SeasonQueries seasons;

  /** Creates the work discovery service with its required collaborators. */
  public WorkDiscoveryService(
      UserReferenceQueries users,
      ParticipantAccountLink accounts,
      OpenTaskPageRepository tasks,
      SeasonQueries seasons) {
    this.users = users;
    this.accounts = accounts;
    this.tasks = tasks;
    this.seasons = seasons;
  }

  @Override
  public QueryPage<OpenTask> openTasks(CurrentActor actor, Scope scope, QueryPage.Request page) {
    requireActive(actor);
    if (!actor.roles().contains(ActorRole.FAIRY_PARTICIPANT)) {
      throw new AccessDeniedForRoleException("participant role is required");
    }
    String participant =
        accounts.participantForAccount(actor.userId()).orElseThrow(RegistrationRequired::new);
    return tasks.page(participant, scope, page);
  }

  @Override
  public CreationOptions creationOptions(CurrentActor actor, UUID planId) {
    requireActive(actor);
    LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.CREATE_TASK);
    var plan = seasons.get(planId);
    return new CreationOptions(
        TaskPreparationPolicy.categoriesForTaskForms(plan.status(), plan.executionRules()));
  }

  private void requireActive(CurrentActor actor) {
    if (users.findActiveUser(actor.userId()).isEmpty()) {
      throw new AccessDeniedForRoleException("active account is required");
    }
  }
}
