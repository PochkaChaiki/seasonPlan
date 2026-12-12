package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.*;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.workflows.application.SeasonDashboard;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class BoundedReadSecurityTest {
    @Test void dashboardRejectsUnmatchedRoleBeforeReading() {
        var actors = mock(CurrentActorProvider.class);
        var users = mock(UserReferenceQueries.class);
        var seasons = mock(SeasonBrowseQueries.class);
        var dashboard = mock(SeasonDashboard.class);
        var actor = new CurrentActor(UUID.randomUUID(), "participant", Set.of(ActorRole.FAIRY_PARTICIPANT));
        when(actors.currentActor()).thenReturn(actor);
        when(users.findActiveUser(actor.userId())).thenReturn(Optional.of(mock(UserReferenceQueries.UserReference.class)));
        var controller = new BoundedReadController(actors, users, seasons, null, null, null, null, null, dashboard);
        assertThatThrownBy(() -> controller.dashboard(UUID.randomUUID(), 20, 0, 0)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(dashboard);
    }
    @Test void plannerCannotReadAnotherCreatorsDashboard() {
        var actors = mock(CurrentActorProvider.class);
        var users = mock(UserReferenceQueries.class);
        var seasons = mock(SeasonBrowseQueries.class);
        var dashboard = mock(SeasonDashboard.class);
        var actor = new CurrentActor(UUID.randomUUID(), "planner", Set.of(ActorRole.FAIRY_PLANNER));
        var id = UUID.randomUUID();
        var summary = mock(SeasonBrowseQueries.Summary.class);
        when(summary.createdBy()).thenReturn(UUID.randomUUID().toString());
        when(seasons.getSummary(id)).thenReturn(summary);
        when(actors.currentActor()).thenReturn(actor);
        when(users.findActiveUser(actor.userId())).thenReturn(Optional.of(new UserReferenceQueries.UserReference(actor.userId(), "planner")));
        var controller = new BoundedReadController(actors, users, seasons, null, null, null, null, null, dashboard);
        assertThatThrownBy(() -> controller.dashboard(id, 20, 0, 0)).isInstanceOf(AccessDeniedForRoleException.class);
        verifyNoInteractions(dashboard);
    }

    @Test void chiefCanReadAnotherCreatorsDashboard() {
        var actors = mock(CurrentActorProvider.class);
        var users = mock(UserReferenceQueries.class);
        var seasons = mock(SeasonBrowseQueries.class);
        var dashboard = mock(SeasonDashboard.class);
        var actor = new CurrentActor(UUID.randomUUID(), "chief", Set.of(ActorRole.CHIEF_GUARDIAN));
        var id = UUID.randomUUID();
        var summary = mock(SeasonBrowseQueries.Summary.class);
        when(summary.createdBy()).thenReturn(UUID.randomUUID().toString());
        when(seasons.getSummary(id)).thenReturn(summary);
        when(actors.currentActor()).thenReturn(actor);
        when(users.findActiveUser(actor.userId())).thenReturn(Optional.of(new UserReferenceQueries.UserReference(actor.userId(), "chief")));
        var controller = new BoundedReadController(actors, users, seasons, null, null, null, null, null, dashboard);
        controller.dashboard(id, 20, 0, 0);
        verify(dashboard).get(eq(id), any(), any());
    }
}
