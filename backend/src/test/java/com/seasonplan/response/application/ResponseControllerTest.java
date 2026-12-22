package com.seasonplan.response.application;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.api.ResponsePolicyUnavailableException;
import com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler;
import com.seasonplan.workflows.adapter.in.web.ResponseController;
import java.util.Set;
import java.util.UUID;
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
                        + "\",\"kind\":\"REGISTER\",\"type\":\"CLIMATE\","
                        + "\"cause\":\"actual\",\"consequences\":\"observed\","
                        + "\"actorId\":\"forged\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("code").value("RESPONSE_POLICY_UNAVAILABLE"));
    verify(commands).execute(any(), eq(actor));
  }
}
