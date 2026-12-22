package com.seasonplan.lifecycle.service;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.reporting.api.SeasonReporting;
import com.seasonplan.workflows.adapter.in.web.ReportingController;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ReportingHttpTest {
  @Test
  void invalidReportInputHasSanitizedTransportError() throws Exception {
    var api = mock(SeasonReporting.class);
    var actors = mock(CurrentActorProvider.class);
    when(api.generate(any(), any(), any()))
        .thenThrow(new IllegalArgumentException("internal details"));
    var mvc =
        MockMvcBuilders.standaloneSetup(new ReportingController(api, actors))
            .setControllerAdvice(
                new com.seasonplan.workflows.adapter.in.web.OperationalRequestExceptionHandler())
            .build();
    mvc.perform(
            post("/season-plans/" + UUID.randomUUID() + "/reports")
                .contentType("application/json")
                .content("{\"title\":\"Report\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Invalid operational request"));
  }

  @Test
  void routesUseTrustedActorAndVersionSpecificExports() throws Exception {
    var api = mock(SeasonReporting.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.CHIEF_GUARDIAN));
    when(actors.currentActor()).thenReturn(actor);
    var mvc = MockMvcBuilders.standaloneSetup(new ReportingController(api, actors)).build();
    UUID plan = UUID.randomUUID();
    UUID report = UUID.randomUUID();
    mvc.perform(
            post("/season-plans/" + plan + "/reports")
                .contentType("application/json")
                .content("{\"title\":\"Result\"}"))
        .andExpect(status().isOk());
    verify(api).generate(plan, "Result", actor);
    mvc.perform(post("/season-plans/" + plan + "/reports/" + report + "/approve"))
        .andExpect(status().isOk());
    verify(api).approve(plan, report, actor);
    when(api.export(plan, 2, SeasonReporting.Format.PDF, actor))
        .thenReturn(new SeasonReporting.Export("result.pdf", "application/pdf", new byte[] {1}));
    mvc.perform(get("/season-plans/" + plan + "/reports/versions/2/export?format=PDF"))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/pdf"));
  }
}
