package com.seasonplan.ritual.application;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.bootstrap.SecurityConfiguration;
import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.adapter.out.spring.SecurityCurrentActorProvider;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.api.PollenResources;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.ritual.api.RitualCommands;
import com.seasonplan.ritual.api.RitualQueries;
import com.seasonplan.workflows.adapter.in.web.MetricController;
import com.seasonplan.workflows.adapter.in.web.PollenExecutionController;
import com.seasonplan.workflows.adapter.in.web.PollenResourceController;
import com.seasonplan.workflows.adapter.in.web.ReferenceController;
import com.seasonplan.workflows.adapter.in.web.ReportingController;
import com.seasonplan.workflows.adapter.in.web.ResponseController;
import com.seasonplan.workflows.adapter.in.web.RitualController;
import com.seasonplan.workflows.adapter.in.web.SeasonControlController;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({
  RitualController.class,
  MetricController.class,
  ResponseController.class,
  PollenExecutionController.class,
  ReportingController.class,
  ReferenceController.class,
  SeasonControlController.class,
  PollenResourceController.class
})
@Import({SecurityConfiguration.class, SecurityCurrentActorProvider.class})
class OperationalHttpSecurityTest {
  @MockBean com.seasonplan.identity.api.UserReferenceQueries activeAccounts;

  @org.junit.jupiter.api.BeforeEach
  void stubActiveSessionDirectory() {
    org.mockito.Mockito.when(
            activeAccounts.findActiveUser(org.mockito.ArgumentMatchers.any(java.util.UUID.class)))
        .thenAnswer(
            request ->
                java.util.Optional.of(
                    new com.seasonplan.identity.api.UserReferenceQueries.UserReference(
                        request.getArgument(0), "Test Account")));
  }

  @Autowired MockMvc mvc;
  @MockBean UserDetailsService users;
  @MockBean com.seasonplan.reference.api.ReferenceData references;
  @MockBean RitualCommands ritual;
  @MockBean RitualQueries rituals;
  @MockBean com.seasonplan.workflows.adapter.in.web.PlanReadAccess readAccess;

  @MockBean MetricIngestion metrics;
  @MockBean ResponseCommands response;
  @MockBean PollenOperations pollen;
  @MockBean PollenResources resources;
  @MockBean com.seasonplan.season.api.OperationalSeasonControl controls;
  @MockBean com.seasonplan.reporting.api.SeasonReporting reporting;

  @Test
  void reportingRequiresSessionCsrfAndTrustedActor() throws Exception {
    UUID plan = UUID.randomUUID();
    String body = "{\"title\":\"Report\"}";
    mvc.perform(get("/season-plans/{id}/reports", plan)).andExpect(status().isUnauthorized());
    var principal =
        new LocalUserDetails(
            UUID.randomUUID(),
            "guardian",
            "Guardian",
            "hash",
            true,
            false,
            Set.of(com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN));
    mvc.perform(
            post("/season-plans/{id}/reports", plan)
                .with(user(principal))
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    when(reporting.generate(any(), any(), any()))
        .thenThrow(new com.seasonplan.reporting.api.ReportPolicyUnavailableException());
    mvc.perform(
            post("/season-plans/{id}/reports", plan)
                .with(user(principal))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("REPORT_POLICY_UNAVAILABLE"));
    verify(reporting)
        .generate(eq(plan), eq("Report"), argThat(a -> a.userId().equals(principal.userId())));
  }

  @Test
  void commandsRequireSessionCsrfAndUseSessionIdentity() throws Exception {
    UUID plan = UUID.randomUUID();
    String body = "{\"operationId\":\"" + UUID.randomUUID() + "\"}";
    mvc.perform(
            post("/season-plans/{id}/ritual-sessions", plan)
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isUnauthorized());
    var principal =
        new LocalUserDetails(
            UUID.randomUUID(),
            "coordinator",
            "Coordinator",
            "hash",
            true,
            false,
            Set.of(com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR));
    mvc.perform(
            post("/season-plans/{id}/ritual-sessions", plan)
                .with(user(principal))
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    when(ritual.start(any(), any()))
        .thenThrow(new com.seasonplan.identity.api.AccessDeniedForRoleException("unapproved"));
    mvc.perform(
            post("/season-plans/{id}/ritual-sessions", plan)
                .with(user(principal))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    verify(ritual).start(any(), argThat(a -> a.userId().equals(principal.userId())));
    for (String route : List.of("measurements", "response-history", "pollen-usage")) {
      mvc.perform(get("/season-plans/{id}/" + route, plan)).andExpect(status().isUnauthorized());
    }
  }

  @Test
  void referenceEvidenceRequiresSessionAndValidationRequiresCsrf() throws Exception {
    mvc.perform(get("/reference/metrics")).andExpect(status().isUnauthorized());
    mvc.perform(get("/reference/calendar-evidence/" + UUID.randomUUID()))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/reference/calendar-validations")
                .with(user("reader"))
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/reference/metrics").with(user("reader"))).andExpect(status().isOk());
    verify(references).metrics();
  }

  @Test
  void resourceAndSeasonControlRoutesUseSessionAuthorityAndFailClosed() throws Exception {
    UUID plan = UUID.randomUUID();
    UUID operation = UUID.randomUUID();
    UUID token = UUID.randomUUID();
    var principal =
        new LocalUserDetails(
            UUID.randomUUID(), "operator", "Operator", "hash", true, false, Set.of());
    var route = "/season-plans/{id}/operational-decisions";
    String body =
        "{\"operationId\":\""
            + operation
            + "\",\"kind\":\"STABILIZE\",\"reason\":\"check\",\"editVersion\":\""
            + token
            + "\",\"actorId\":\""
            + UUID.randomUUID()
            + "\"}";
    mvc.perform(post(route, plan).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post(route, plan).with(user(principal)).contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    when(controls.execute(any(), any()))
        .thenThrow(
            new com.seasonplan.season.api.OperationalPolicyUnavailableException(
                "season-operational-control-v1"));
    mvc.perform(
            post(route, plan)
                .with(user(principal))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("OPERATIONAL_POLICY_UNAVAILABLE"));
    verify(controls)
        .execute(
            argThat(
                cmd ->
                    cmd.operationId().equals(operation)
                        && cmd.planId().equals(plan)
                        && cmd.editVersion().equals(token)),
            argThat(actor -> actor.userId().equals(principal.userId())));
    mvc.perform(get("/pollen-capacity")).andExpect(status().isUnauthorized());
    mvc.perform(get("/season-plans/{id}/pollen-operations/{operation}", plan, operation))
        .andExpect(status().isUnauthorized());
    when(resources.calculate(any(), any()))
        .thenThrow(new PollenPolicyUnavailableException("pollen-demand-v1"));
    mvc.perform(
            post("/season-plans/{id}/pollen-demand", plan)
                .with(user(principal))
                .with(csrf())
                .contentType("application/json")
                .content("{\"operationId\":\"" + operation + "\",\"materialRevision\":1}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.policy").value("pollen-demand-v1"));
  }
}
