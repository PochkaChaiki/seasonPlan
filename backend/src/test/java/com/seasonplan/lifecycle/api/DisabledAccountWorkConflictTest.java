package com.seasonplan.lifecycle.api;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.season.api.SeasonPlanning;
import com.seasonplan.work.api.AssignmentReplanning;
import com.seasonplan.work.api.WorkPreparation;
import com.seasonplan.workflows.adapter.in.web.AssignmentReplanningController;
import com.seasonplan.workflows.adapter.in.web.LifecycleController;
import com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler;
import com.seasonplan.workflows.adapter.in.web.ResponseController;
import jakarta.servlet.ServletException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DisabledAccountWorkConflictTest {
  private final WorkPreparation work = mock(WorkPreparation.class);
  private final AssignmentReplanning replanning = mock(AssignmentReplanning.class);
  private final ResponseCommands response = mock(ResponseCommands.class);
  private final SeasonPlanning planning = mock(SeasonPlanning.class);
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    CurrentActorProvider actors =
        () ->
            new CurrentActor(
                UUID.randomUUID(),
                "operator",
                Set.of(ActorRole.TALENT_COORDINATOR, ActorRole.FAIRY_PLANNER));
    mvc =
        MockMvcBuilders.standaloneSetup(
                new LifecycleController(planning, null, work, actors, null, null),
                new AssignmentReplanningController(replanning, null, actors),
                new ResponseController(response, actors, null))
            .setControllerAdvice(new LifecycleExceptionHandler())
            .build();
  }

  @Test
  void assignmentOfWorkToDisabledAccountReturnsSpecificConflict() throws Exception {
    when(work.assignFairy(any(), any(), any(), any(), any(), any(), any()))
        .thenThrow(checkViolation("linked account is disabled"));
    expectDisabledAccount(assignment());
  }

  @Test
  void replacementWithDisabledAccountReturnsSpecificConflict() throws Exception {
    when(replanning.replace(any(), any())).thenThrow(checkViolation("linked account is disabled"));
    expectDisabledAccount(
        post("/tasks/{task}/assignments/{assignment}/replace", UUID.randomUUID(), UUID.randomUUID())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"operationId":"%s","participantId":"fairy"}
                """
                    .formatted(UUID.randomUUID())));
  }

  @Test
  void correctionAssignedToDisabledAccountReturnsSpecificConflict() throws Exception {
    when(response.execute(any(), any())).thenThrow(checkViolation("linked account is disabled"));
    UUID plan = UUID.randomUUID();
    expectDisabledAccount(
        post("/season-plans/{id}/response-commands", plan)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"operationId":"%s","planId":"%s","kind":"CREATE_CORRECTION",
                 "description":"Correction","owner":"%s","deadline":"2030-01-01T10:00:00Z"}
                """
                    .formatted(UUID.randomUUID(), plan, UUID.randomUUID())));
  }

  @Test
  void draftCreationLosingDeactivationRaceReturnsCreatorConflict() throws Exception {
    when(planning.createDraft(any(), any(), any()))
        .thenThrow(checkViolation("season plan creator account is disabled"));
    mvc.perform(post("/season-plans").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_CREATOR_ACCOUNT_DISABLED"))
        .andExpect(jsonPath("$.message").isNotEmpty());
  }

  @Test
  void unrelatedCheckViolationKeepsItsOriginalError() {
    var failure = checkViolation("another database check failed");
    when(work.assignFairy(any(), any(), any(), any(), any(), any(), any())).thenThrow(failure);
    assertThatThrownBy(() -> mvc.perform(assignment()))
        .isInstanceOf(ServletException.class)
        .hasCause(failure);
  }

  private void expectDisabledAccount(MockHttpServletRequestBuilder request) throws Exception {
    mvc.perform(request)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ASSIGNEE_ACCOUNT_DISABLED"))
        .andExpect(jsonPath("$.message").isNotEmpty());
  }

  private MockHttpServletRequestBuilder assignment() {
    return post("/tasks/{id}/assignments", UUID.randomUUID())
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"fairyId":"fairy","role":"role","talent":"water","status":"PROPOSED"}
            """);
  }

  private DataIntegrityViolationException checkViolation(String detail) {
    var message = new ServerErrorMessage("SERROR\0C23514\0M" + detail + "\0WPL/pgSQL function\0\0");
    return new DataIntegrityViolationException(
        "Assignment write failed", new PSQLException(message));
  }
}
