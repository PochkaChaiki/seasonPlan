package com.seasonplan.ritual.application;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.ritual.api.RitualCommands;
import com.seasonplan.ritual.api.RitualPolicyUnavailableException;
import com.seasonplan.ritual.api.RitualQueries;
import com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler;
import com.seasonplan.workflows.adapter.in.web.RitualController;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RitualControllerTest {
  @Test
  void protocolAndFailureUseTrustedActor() throws Exception {
    var commands = mock(RitualCommands.class);
    var actors = mock(CurrentActorProvider.class);
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    when(actors.currentActor()).thenReturn(actor);
    UUID session = UUID.randomUUID();
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new RitualController(commands, mock(RitualQueries.class), actors))
            .build();
    mvc.perform(
            post("/ritual-sessions/{id}/events", session)
                .contentType("application/json")
                .content("{\"type\":\"DIAGNOSTIC\",\"payload\":\"observed\"}"))
        .andExpect(status().isOk());
    verify(commands)
        .event(new RitualCommands.ProtocolEvent(session, "DIAGNOSTIC", "observed"), actor);
    mvc.perform(
            post("/ritual-sessions/{id}/finish", session)
                .contentType("application/json")
                .content("{\"failureCode\":\"FAILED\",\"failureMessage\":\"actual failure\"}"))
        .andExpect(status().isOk());
    verify(commands).finish(new RitualCommands.Finish(session, "FAILED", "actual failure"), actor);
  }

  @Test
  void startUsesTrustedActorAndUnavailableIsExplicit() throws Exception {
    var commands = mock(RitualCommands.class);
    var actors = mock(CurrentActorProvider.class);
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    when(actors.currentActor()).thenReturn(actor);
    UUID plan = UUID.randomUUID();
    UUID operation = UUID.randomUUID();
    var request = new RitualCommands.Start(operation, plan);
    when(commands.start(request, actor)).thenThrow(new RitualPolicyUnavailableException());
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new RitualController(commands, mock(RitualQueries.class), actors))
            .setControllerAdvice(new LifecycleExceptionHandler())
            .build();
    mvc.perform(
            post("/season-plans/{id}/ritual-sessions", plan)
                .contentType("application/json")
                .content("{\"operationId\":\"" + operation + "\",\"actorId\":\"forged\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("code").value("RITUAL_POLICY_UNAVAILABLE"));
    verify(commands).start(request, actor);
  }
}
