package com.seasonplan.response.application;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.seasonplan.identity.api.*;
import com.seasonplan.response.api.*;
import com.seasonplan.workflows.adapter.in.web.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ResponseControllerTest {
  @Test
  void manualCommandUsesTrustedIdentityAndStableUnavailable() throws Exception {
    var commands = mock(ResponseCommands.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "controller", Set.of(ActorRole.CHIEF_GUARDIAN));
    when(actors.currentActor()).thenReturn(actor);
    when(commands.execute(any(), eq(actor))).thenThrow(new ResponsePolicyUnavailableException());
    UUID plan = UUID.randomUUID();
    var mvc =
        MockMvcBuilders.standaloneSetup(new ResponseController(commands, actors, null))
            .setControllerAdvice(new LifecycleExceptionHandler())
            .build();
    mvc.perform(
            post("/season-plans/{id}/response-commands", plan)
                .contentType("application/json")
                .content(
                    "{\"operationId\":\""
                        + UUID.randomUUID()
                        + "\",\"planId\":\""
                        + plan
                        + "\",\"kind\":\"REGISTER\",\"type\":\"CLIMATE\",\"cause\":\"actual\",\"consequences\":\"observed\",\"actorId\":\"forged\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("code").value("RESPONSE_POLICY_UNAVAILABLE"));
    verify(commands).execute(any(), eq(actor));
  }
}
