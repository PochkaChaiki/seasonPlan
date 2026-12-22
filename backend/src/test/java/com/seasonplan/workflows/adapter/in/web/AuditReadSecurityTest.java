package com.seasonplan.workflows.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditQueries;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.UserReferenceQueries;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditReadSecurityTest {
  @Test
  void rejectsUnmatchedRoleBeforeQuery() {
    var audit = mock(AuditQueries.class);
    var actors = mock(CurrentActorProvider.class);
    var users = mock(UserReferenceQueries.class);
    var actor =
        new CurrentActor(UUID.randomUUID(), "participant", Set.of(ActorRole.FAIRY_PARTICIPANT));
    when(actors.currentActor()).thenReturn(actor);
    when(users.findActiveUser(actor.userId()))
        .thenReturn(
            Optional.of(new UserReferenceQueries.UserReference(actor.userId(), "participant")));
    var controller = new AuditQueryController(audit, actors, users);
    assertThatThrownBy(() -> controller.search(null, null, null, null, null, null, 10, 0))
        .isInstanceOf(RuntimeException.class);
    verifyNoInteractions(audit);
  }
}
