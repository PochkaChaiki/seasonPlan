package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.seasonplan.audit.api.*;
import com.seasonplan.identity.api.*;
import com.seasonplan.season.api.*;
import com.seasonplan.work.api.ParticipantQueries;
import com.seasonplan.work.application.port.*;
import com.seasonplan.work.domain.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AssignmentParticipationServiceTest {
  @Test
  void unlinkedAccountCannotConfirmEvenWithParticipantRole() {
    var tasks = mock(MagicTaskRepository.class);
    var assignments = mock(FairyAssignmentRepository.class);
    var directory = mock(ParticipantAccountLink.class);
    var audit = mock(AuditTrail.class);
    var service =
        new AssignmentParticipationService(
            tasks,
            assignments,
            directory,
            mock(SeasonQueries.class),
            audit,
            new CommandTransaction() {
              public <T> T create(java.util.function.Supplier<T> action) {
                return action.get();
              }

              public <T> T execute(UUID id, java.util.function.Supplier<T> action) {
                return action.get();
              }
            },
            Clock.systemUTC(),
            mock(ParticipantQueries.class));
    var actor =
        new CurrentActor(UUID.randomUUID(), "participant", Set.of(ActorRole.FAIRY_PARTICIPANT));
    assertThatThrownBy(() -> service.confirm(UUID.randomUUID(), UUID.randomUUID(), actor))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(assignments, audit);
  }
}
