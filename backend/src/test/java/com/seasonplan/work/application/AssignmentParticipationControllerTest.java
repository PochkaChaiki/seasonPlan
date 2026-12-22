package com.seasonplan.work.application;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.api.AssignmentParticipation;
import com.seasonplan.work.api.AssignmentReplanning;
import com.seasonplan.work.api.ExecutionFacts;
import com.seasonplan.work.api.ExecutionKind;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProvisioning;
import com.seasonplan.work.api.ParticipantQueries;
import com.seasonplan.work.api.ReplacementFacts;
import com.seasonplan.work.api.ReplacementRequest;
import com.seasonplan.work.api.RequiredWorkFacts;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkExecution;
import com.seasonplan.work.api.WorkQueries;
import com.seasonplan.work.api.WorkTaskQueries;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.workflows.adapter.in.web.AssignmentParticipationController;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AssignmentParticipationControllerTest {
  @Test
  void unavailableExecutionPolicyReturnsStableUnavailableCode() throws Exception {
    var execution = mock(WorkExecution.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "operator", Set.of());
    when(actors.currentActor()).thenReturn(actor);
    when(execution.record(
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(actor)))
        .thenAnswer(
            call -> {
              new UnavailableWorkExecutionPolicy().require(actor, call.getArgument(0));
              return null;
            });
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new com.seasonplan.workflows.adapter.in.web.WorkExecutionController(
                    execution, actors, null, null))
            .setControllerAdvice(
                new com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler())
            .build();
    mvc.perform(
            post("/tasks/{id}/execution", UUID.randomUUID())
                .contentType("application/json")
                .content("{\"operationId\":\"" + UUID.randomUUID() + "\",\"kind\":\"COMPLETE\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("code").value("WORK_POLICY_UNAVAILABLE"))
        .andExpect(jsonPath("policy").value("work-execution"));
  }

  @Test
  void taskDetailAndFilteredQueriesUseOwnerFacts() throws Exception {
    var tasks = mock(WorkQueries.class);
    var queries = mock(WorkTaskQueries.class);
    UUID task = UUID.randomUUID();
    UUID plan = UUID.randomUUID();
    when(tasks.get(task))
        .thenReturn(
            new TaskFacts(
                task,
                plan,
                "Task",
                "",
                "water",
                null,
                com.seasonplan.work.domain.MagicTaskStatus.COMPLETED,
                "WEATHER"));
    when(queries.requiredWork(plan))
        .thenReturn(List.of(new RequiredWorkFacts(task, "WEATHER", true)));
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new com.seasonplan.workflows.adapter.in.web.WorkTaskQueryController(
                    tasks,
                    queries,
                    mock(com.seasonplan.workflows.adapter.in.web.PlanReadAccess.class)))
            .build();
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/tasks/{id}", task))
        .andExpect(status().isOk())
        .andExpect(jsonPath("title").value("Task"));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/season-plans/{id}/required-work", plan))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].complete").value(true));
  }

  @Test
  void provisioningDoesNotTakeActorFromBody() throws Exception {
    var provisioning = mock(ParticipantProvisioning.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "operator", Set.of());
    when(actors.currentActor()).thenReturn(actor);
    var facts = new ParticipantFacts("fairy", "Fairy", Set.of("water"), List.of());
    when(provisioning.provision(facts, null, actor)).thenReturn(facts);
    MockMvcBuilders.standaloneSetup(
            new com.seasonplan.workflows.adapter.in.web.ParticipantProvisionController(
                provisioning, actors))
        .build()
        .perform(
            post("/work-participants")
                .contentType("application/json")
                .content(
                    "{\"participant\":{\"id\":\"fairy\",\"displayName\":\"Fairy\","
                        + "\"talents\":[\"water\"],\"availability\":[]}}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("id").value("fairy"));
    verify(provisioning).provision(facts, null, actor);
  }

  @Test
  void executionUsesServerActorAndKeepsResultOptional() throws Exception {
    var execution = mock(WorkExecution.class);
    var actors = mock(CurrentActorProvider.class);
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    when(actors.currentActor()).thenReturn(actor);
    UUID task = UUID.randomUUID();
    UUID operation = UUID.randomUUID();
    var request = new ExecutionRequest(operation, task, ExecutionKind.COMPLETE, null);
    when(execution.record(request, actor))
        .thenReturn(
            new ExecutionFacts(
                request,
                actor.userId().toString(),
                Instant.parse("2026-01-01T00:00:00Z"),
                "AUTHENTICATED_COMMAND_V1",
                "test-v1",
                List.of()));
    MockMvcBuilders.standaloneSetup(
            new com.seasonplan.workflows.adapter.in.web.WorkExecutionController(
                execution, actors, null, null))
        .build()
        .perform(
            post("/tasks/{task}/execution", task)
                .contentType("application/json")
                .content("{\"operationId\":\"" + operation + "\",\"kind\":\"COMPLETE\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("actorId").value(actor.userId().toString()));
    verify(execution).record(request, actor);
  }

  @Test
  void replacementUsesTrustedActorAndOperationIdentity() throws Exception {
    var replanning = mock(AssignmentReplanning.class);
    var actors = mock(CurrentActorProvider.class);
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    when(actors.currentActor()).thenReturn(actor);
    UUID task = UUID.randomUUID();
    UUID assignment = UUID.randomUUID();
    UUID operation = UUID.randomUUID();
    var request = new ReplacementRequest(operation, task, assignment, "new-fairy");
    when(replanning.replace(request, actor))
        .thenReturn(
            new ReplacementFacts(
                request,
                UUID.randomUUID(),
                actor.userId().toString(),
                Instant.parse("2026-01-01T00:00:00Z"),
                "test-v1"));
    MockMvcBuilders.standaloneSetup(
            new com.seasonplan.workflows.adapter.in.web.AssignmentReplanningController(
                replanning, mock(ParticipantQueries.class), actors))
        .build()
        .perform(
            post("/tasks/{task}/assignments/{assignment}/replace", task, assignment)
                .contentType("application/json")
                .content("{\"operationId\":\"" + operation + "\",\"participantId\":\"new-fairy\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("policyVersion").value("test-v1"));
    verify(replanning).replace(request, actor);
  }

  @Test
  void confirmationUsesSessionActorNotCallerBody() throws Exception {
    var participation = mock(AssignmentParticipation.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "linked", Set.of(ActorRole.FAIRY_PARTICIPANT));
    UUID task = UUID.randomUUID();
    UUID assignment = UUID.randomUUID();
    when(actors.currentActor()).thenReturn(actor);
    when(participation.confirm(task, assignment, actor))
        .thenReturn(
            new AssignmentFacts(
                assignment,
                task,
                "fairy",
                "LEAD",
                "water",
                AssignmentStatus.CONFIRMED,
                Instant.parse("2026-01-01T00:00:00Z")));
    MockMvcBuilders.standaloneSetup(new AssignmentParticipationController(participation, actors))
        .build()
        .perform(
            post("/tasks/{task}/assignments/{assignment}/confirm", task, assignment)
                .contentType("application/json")
                .content("{\"actorId\":\"forged\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("status").value("CONFIRMED"));
    verify(participation).confirm(task, assignment, actor);
  }
}
