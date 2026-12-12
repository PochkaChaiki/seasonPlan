package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.audit.api.AuditQueries;
import com.seasonplan.identity.api.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class AuditReadSecurityTest {
    @Test void rejectsUnmatchedRoleBeforeQuery() {
        var audit = mock(AuditQueries.class);
        var actors = mock(CurrentActorProvider.class);
        var users = mock(UserReferenceQueries.class);
        var actor = new CurrentActor(UUID.randomUUID(), "participant", Set.of(ActorRole.FAIRY_PARTICIPANT));
        when(actors.currentActor()).thenReturn(actor);
        when(users.findActiveUser(actor.userId())).thenReturn(Optional.of(new UserReferenceQueries.UserReference(actor.userId(), "participant")));
        var controller = new AuditQueryController(audit, actors, users);
        assertThatThrownBy(() -> controller.search(null, null, null, null, null, null, 10, 0)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(audit);
    }
}
