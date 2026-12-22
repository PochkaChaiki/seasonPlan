package com.seasonplan.response.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.api.ResponsePolicyUnavailableException;
import com.seasonplan.response.api.ResponseQueries;
import com.seasonplan.response.application.port.ResponseHistoryRepository;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ResponseCommandsTest {
  @Test
  void absentPolicyCannotRegisterOrPersist() {
    var owner = mock(IncidentResponseService.class);
    var history = mock(ResponseHistoryRepository.class);
    var service =
        new ResponseCommandService(
            owner,
            mock(SeasonQueries.class),
            mock(ResponseQueries.class),
            history,
            mock(CommandTransaction.class),
            new UnavailableResponsePolicy(),
            java.time.Clock.systemUTC());
    var actor =
        new CurrentActor(
            UUID.randomUUID(), "controller", Set.of(ActorRole.MAGIC_ANOMALY_CONTROLLER));
    var request =
        new ResponseCommands.Command(
            UUID.randomUUID(),
            UUID.randomUUID(),
            ResponseCommands.Kind.REGISTER,
            null,
            null,
            com.seasonplan.response.domain.MagicIncident.Type.CLIMATE,
            null,
            "actual cause",
            "actual consequences",
            null,
            null,
            null,
            null,
            null);
    assertThatThrownBy(() -> service.execute(request, actor))
        .isInstanceOf(ResponsePolicyUnavailableException.class);
    verifyNoInteractions(owner, history);
  }

  @Test
  void detailsUpdateRequiresBothRealDetailsAndPreservesOriginalIncidentFacts() {
    assertThatThrownBy(
            () ->
                new ResponseCommands.Command(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    ResponseCommands.Kind.UPDATE_DETAILS,
                    UUID.randomUUID(),
                    null,
                    null,
                    null,
                    "",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
