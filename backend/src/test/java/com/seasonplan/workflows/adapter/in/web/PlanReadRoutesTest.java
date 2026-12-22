package com.seasonplan.workflows.adapter.in.web;

import static com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE;
import static com.seasonplan.season.domain.SeasonPlanStatus.DRAFT;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkExecution;
import com.seasonplan.work.api.WorkQueries;
import com.seasonplan.work.api.WorkTaskQueries;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlanReadRoutesTest {
  @Test
  void legacyReadsDenyParticipantsBeforeQueryingData() {
    var actors = mock(CurrentActorProvider.class);
    var seasons = mock(SeasonBrowseQueries.class);
    var id = UUID.randomUUID();
    when(actors.currentActor())
        .thenReturn(
            new CurrentActor(
                UUID.randomUUID(), "participant", Set.of(ActorRole.FAIRY_PARTICIPANT)));
    when(seasons.getSummary(id))
        .thenReturn(
            new SeasonBrowseQueries.Summary(id, "season", ACTIVE, "owner", "owner", null, null, 0));
    var access = new PlanReadAccess(actors, seasons, activeUsers());
    var metrics = mock(MetricIngestion.class);
    var responses = mock(ResponseCommands.class);
    var work = mock(WorkQueries.class);
    var queries = mock(WorkTaskQueries.class);
    assertThatThrownBy(() -> new MetricController(metrics, actors, access).history(id))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> new ResponseController(responses, actors, access).incidents(id))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> new WorkTaskQueryController(work, queries, access).required(id))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(metrics, responses, work, queries);
  }

  @Test
  void boundedAndLegacyMeasurementsUseSamePhaseRule() {
    var actors = mock(CurrentActorProvider.class);
    var users = mock(UserReferenceQueries.class);
    var seasons = mock(SeasonBrowseQueries.class);
    var ingestion = mock(MetricIngestion.class);
    var history = mock(com.seasonplan.monitoring.api.MetricHistoryQueries.class);
    var id = UUID.randomUUID();
    var actor = new CurrentActor(UUID.randomUUID(), "climate", Set.of(ActorRole.CLIMATE_BALANCER));
    when(actors.currentActor()).thenReturn(actor);
    when(users.findActiveUser(actor.userId()))
        .thenReturn(Optional.of(mock(UserReferenceQueries.UserReference.class)));
    when(seasons.getSummary(id))
        .thenReturn(
            new SeasonBrowseQueries.Summary(id, "season", ACTIVE, "owner", "owner", null, null, 0));
    var legacy =
        new MetricController(ingestion, actors, new PlanReadAccess(actors, seasons, activeUsers()));
    var bounded =
        new BoundedReadController(actors, users, seasons, null, null, history, null, null, null);
    legacy.history(id);
    bounded.measurements(id, null, null, null, null, 20, 0);
    verify(ingestion).history(id);
    verify(history).history(eq(id), any(), any());
    when(seasons.getSummary(id))
        .thenReturn(
            new SeasonBrowseQueries.Summary(id, "season", DRAFT, "owner", "owner", null, null, 0));
    assertThatThrownBy(() -> legacy.history(id)).isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> bounded.measurements(id, null, null, null, null, 20, 0))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void taskExecutionHistoryChecksOwningPlan() {
    var actors = mock(CurrentActorProvider.class);
    var seasons = mock(SeasonBrowseQueries.class);
    var work = mock(WorkQueries.class);
    var execution = mock(WorkExecution.class);
    var plan = UUID.randomUUID();
    var task = UUID.randomUUID();
    when(work.get(task))
        .thenReturn(new TaskFacts(task, plan, "task", "", "talent", null, null, "category"));
    when(actors.currentActor())
        .thenReturn(
            new CurrentActor(
                UUID.randomUUID(), "participant", Set.of(ActorRole.FAIRY_PARTICIPANT)));
    when(seasons.getSummary(plan))
        .thenReturn(
            new SeasonBrowseQueries.Summary(
                plan, "season", ACTIVE, "owner", "owner", null, null, 0));
    var controller =
        new WorkExecutionController(
            execution, actors, work, new PlanReadAccess(actors, seasons, activeUsers()));
    assertThatThrownBy(() -> controller.history(task))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(execution);
  }

  @Test
  void inactiveAccountCannotUseLegacyRead() {
    var actors = mock(CurrentActorProvider.class);
    var users = mock(UserReferenceQueries.class);
    var seasons = mock(SeasonBrowseQueries.class);
    var actor = new CurrentActor(UUID.randomUUID(), "chief", Set.of(ActorRole.CHIEF_GUARDIAN));
    when(actors.currentActor()).thenReturn(actor);
    var access = new PlanReadAccess(actors, seasons, users);
    assertThatThrownBy(() -> access.require(UUID.randomUUID(), PlanReadPolicy.Capability.PLAN))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    verifyNoInteractions(seasons);
  }

  private UserReferenceQueries activeUsers() {
    var users = mock(UserReferenceQueries.class);
    when(users.findActiveUser(any()))
        .thenReturn(Optional.of(mock(UserReferenceQueries.UserReference.class)));
    return users;
  }
}
