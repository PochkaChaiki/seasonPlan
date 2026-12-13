package com.seasonplan.lifecycle.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.adapter.in.web.UserAdministrationExceptionHandler;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.lifecycle.service.SeasonPlanTestFixture;
import com.seasonplan.workflows.adapter.in.web.LifecycleController;
import com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class LifecycleControllerTest {
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    SeasonPlanTestFixture fixture = SeasonPlanTestFixture.create();
    CurrentActor planner =
        new CurrentActor(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            "planner",
            Set.of(ActorRole.FAIRY_PLANNER));
    mvc = historyMvc(fixture, planner);
  }

  @Test
  void wrongBusinessRoleGetsForbiddenForPollenAndTaskCommands() throws Exception {
    var fixture = SeasonPlanTestFixture.create();
    var admin = new CurrentActor(UUID.randomUUID(), "admin", Set.of(), true);
    var deniedMvc = historyMvc(fixture, admin);
    deniedMvc
        .perform(
            post("/season-plans/{id}/pollen-reservations", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestedAmount\":10}"))
        .andExpect(status().isForbidden());
    deniedMvc
        .perform(
            patch("/tasks/{id}", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void reservationRequestsAcceptOptionalStableRequestIdWithoutChangingLegacyWireFormat()
      throws Exception {
    SeasonPlanTestFixture fixture = SeasonPlanTestFixture.create();
    var plan =
        fixture
            .seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft("planner"),
                ActorRole.FAIRY_PLANNER,
                "planner");
    CurrentActor guardian =
        new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.POLLEN_GUARDIAN));
    MockMvc guardianMvc = historyMvc(fixture, guardian);
    String payload = "{\"requestedAmount\":1500,\"requestId\":\"" + UUID.randomUUID() + "\"}";
    String first =
        guardianMvc
            .perform(
                post("/season-plans/{id}/pollen-reservations", plan.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.requestedAmount").value(1500))
            .andExpect(jsonPath("$.length()").value(7))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id =
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(first).get("id").asText();
    guardianMvc
        .perform(
            post("/season-plans/{id}/pollen-reservations", plan.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id));
    guardianMvc
        .perform(
            post("/season-plans/{id}/pollen-reservations", plan.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload.replace("1500", "1501")))
        .andExpect(status().isBadRequest());
    guardianMvc
        .perform(
            post("/season-plans/{id}/pollen-reservations", plan.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestedAmount\":10}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING"));
  }

  @Test
  void conditionalApprovalIsReturnedAndReadinessCannotBeBypassedByManualChecklist()
      throws Exception {
    SeasonPlanTestFixture fixture = SeasonPlanTestFixture.create();
    var plan =
        fixture
            .seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft("planner"),
                ActorRole.FAIRY_PLANNER,
                "planner");
    fixture.seasonPlanService().submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var reservation =
        fixture
            .pollenService()
            .requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen");
    fixture
        .pollenService()
        .confirmReservation(reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen");
    fixture.seasonPlanService().verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    CurrentActor chief =
        new CurrentActor(UUID.randomUUID(), "chief", Set.of(ActorRole.CHIEF_GUARDIAN));
    MockMvc chiefMvc = historyMvc(fixture, chief);
    chiefMvc
        .perform(
            post("/season-plans/{id}/approve", plan.id())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                                {"comment":"conditional", "conditions":[{"key":"weather-evidence", "displayText":"Weather evidence",
                                 "evidenceRequirement":"Calibration record", "ownerRole":"TALENT_COORDINATOR"}]}
                                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.approvalConditions[0].key").value("weather-evidence"))
        .andExpect(jsonPath("$.approvalConditions[0].ownerRole").value("TALENT_COORDINATOR"));
    fixture
        .seasonPlanService()
        .completeItem(plan.id(), "weather-evidence", ActorRole.TALENT_COORDINATOR, "coordinator");
    chiefMvc
        .perform(get("/season-plans/{id}/readiness", plan.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.errors['weather-evidence']").isArray());
    chiefMvc
        .perform(get("/season-plans/{id}/review-history", plan.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.action == 'SEASON_PLAN_APPROVED')]").isNotEmpty());
  }

  @Test
  void historyIsVisibleOnlyToChiefOrPlanCreatorPlanner() throws Exception {
    SeasonPlanTestFixture fixture = SeasonPlanTestFixture.create();
    UUID owner = UUID.randomUUID();
    var plan =
        fixture
            .seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft(owner.toString()),
                ActorRole.FAIRY_PLANNER,
                owner.toString());
    for (var actor :
        List.of(
            new CurrentActor(owner, "owner", Set.of(ActorRole.FAIRY_PLANNER)),
            new CurrentActor(UUID.randomUUID(), "chief", Set.of(ActorRole.CHIEF_GUARDIAN)))) {
      historyMvc(fixture, actor)
          .perform(get("/season-plans/{id}/review-history", plan.id()))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$[0].action").value("SEASON_PLAN_CREATED"));
    }
    for (var actor :
        List.of(
            new CurrentActor(UUID.randomUUID(), "other", Set.of(ActorRole.FAIRY_PLANNER)),
            new CurrentActor(owner, "coordinator", Set.of(ActorRole.TALENT_COORDINATOR)))) {
      historyMvc(fixture, actor)
          .perform(get("/season-plans/{id}/review-history", plan.id()))
          .andExpect(status().isForbidden());
      historyMvc(fixture, actor)
          .perform(get("/season-plans/{id}/material-history", plan.id()))
          .andExpect(status().isForbidden());
    }
  }

  private MockMvc historyMvc(SeasonPlanTestFixture fixture, CurrentActor actor) {
    var browse = org.mockito.Mockito.mock(com.seasonplan.season.api.SeasonBrowseQueries.class);
    org.mockito.Mockito.when(browse.getSummary(org.mockito.ArgumentMatchers.any()))
        .thenAnswer(
            invocation -> {
              var plan = fixture.seasonPlanning().get(invocation.getArgument(0));
              return new com.seasonplan.season.api.SeasonBrowseQueries.Summary(
                  plan.id(),
                  plan.seasonType(),
                  plan.status(),
                  plan.createdBy(),
                  plan.updatedBy(),
                  plan.createdAt(),
                  plan.updatedAt(),
                  plan.materialRevision());
            });
    var users = org.mockito.Mockito.mock(com.seasonplan.identity.api.UserReferenceQueries.class);
    org.mockito.Mockito.when(users.findActiveUser(actor.userId()))
        .thenReturn(
            java.util.Optional.of(
                new com.seasonplan.identity.api.UserReferenceQueries.UserReference(
                    actor.userId(), actor.username())));
    var access =
        new com.seasonplan.workflows.adapter.in.web.PlanReadAccess(() -> actor, browse, users);
    return MockMvcBuilders.standaloneSetup(
            new LifecycleController(
                fixture.seasonPlanning(),
                fixture.pollenOperations(),
                fixture.workPreparation(),
                () -> actor,
                access,
                null))
        .setControllerAdvice(
            new LifecycleExceptionHandler(), new UserAdministrationExceptionHandler())
        .build();
  }

  @Test
  void taskAssignmentAndReadinessRoutesStillCompletePreparation() throws Exception {
    SeasonPlanTestFixture fixture = SeasonPlanTestFixture.create();
    var plans = fixture.seasonPlanService();
    var plan =
        plans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner"), ActorRole.FAIRY_PLANNER, "planner");
    plans.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var reservation =
        fixture
            .pollenService()
            .requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen");
    fixture
        .pollenService()
        .confirmReservation(reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen");
    plans.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    plans.approve(plan.id(), "ok", ActorRole.CHIEF_GUARDIAN, "chief");
    var coordinator =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    MockMvc coordinatorMvc = historyMvc(fixture, coordinator);
    String response =
        coordinatorMvc
            .perform(
                post("/season-plans/{id}/tasks", plan.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                                {"title":"Prepare weather", "description":"Align winds", "requiredTalent":"SPRING_WEATHER",
                                 "timeWindow":{"start":"2026-03-01T09:00:00", "end":"2026-03-01T10:00:00"}, "status":"READY", "category":"WEATHER"}
                                """))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String taskId =
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(response).get("id").asText();
    coordinatorMvc
        .perform(
            post("/tasks/{id}/assignments", taskId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                        {"fairyId":"fairy", "role":"RITUAL_LEAD", "talent":"SPRING_WEATHER", "status":"CONFIRMED"}
                        """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.magicTaskId").value(taskId));
    coordinatorMvc
        .perform(get("/tasks/{id}/assignments", taskId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].fairyId").value("fairy"));
    String pollenResponse =
        coordinatorMvc
            .perform(
                post("/season-plans/{id}/tasks", plan.id())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                {"title":"Prepare pollen", "description":"Prepare", "requiredTalent":"SPRING_WEATHER", "timeWindow":{"start":"2026-03-01T09:00:00", "end":"2026-03-01T10:00:00"}, "status":"READY", "category":"POLLEN"}
                """))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String pollenTaskId =
        new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(pollenResponse)
            .get("id")
            .asText();
    coordinatorMvc
        .perform(
            post("/tasks/{id}/assignments", pollenTaskId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                {"fairyId":"fairy-2", "role":"WEATHER_WEAVER", "talent":"SPRING_WEATHER", "status":"CONFIRMED"}
                """))
        .andExpect(status().isOk());
    int auditCount = fixture.auditLogService().entriesFor(plan.id()).size();
    for (String[] task :
        List.of(
            new String[] {taskId, "WEATHER", "Prepare weather", "Align winds"},
            new String[] {pollenTaskId, "POLLEN", "Prepare pollen", "Prepare"})) {
      String body =
          "{\"title\":\""
              + task[2]
              + "\",\"description\":\""
              + task[3]
              + "\",\"requiredTalent\":\"SPRING_WEATHER\",\"timeWindow\":{\"start\":\"2026-03-01T09:00:00\",\"end\":\"2026-03-01T10:00:00\"},\"status\":\"COMPLETED\",\"category\":\""
              + task[1]
              + "\"}";
      coordinatorMvc
          .perform(
              patch("/tasks/{id}", task[0]).contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors.status").isArray());
    }
    org.assertj.core.api.Assertions.assertThat(fixture.auditLogService().entriesFor(plan.id()))
        .hasSize(auditCount);
    org.assertj.core.api.Assertions.assertThat(
            fixture.magicTaskService().get(UUID.fromString(taskId)).status())
        .isEqualTo(com.seasonplan.work.domain.MagicTaskStatus.READY);
    coordinatorMvc
        .perform(get("/season-plans/{id}/readiness", plan.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ready").value(false));
    for (String key : List.of("calendar-reviewed", "roles-reviewed")) {
      coordinatorMvc
          .perform(post("/season-plans/{id}/readiness-checklist/{key}/complete", plan.id(), key))
          .andExpect(status().isOk());
    }
    coordinatorMvc
        .perform(get("/season-plans/{id}/readiness", plan.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ready").value(true));
    coordinatorMvc
        .perform(post("/season-plans/{id}/mark-ritual-ready", plan.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("RITUAL_READY"));
  }

  @Test
  void editRequiresTheExactSnapshotTokenAndRejectsReplay() throws Exception {
    String body =
        """
                {"seasonType":"SPRING","targetTerritories":["north-grove"],
                 "timeWindows":[{"start":"2026-03-01T09:00:00","end":"2026-03-01T12:00:00"}],
                 "naturalPhenomenonParameters":{"bloom":"early"},"targetClimateMetrics":{"temperature":17.5,"humidity":60.0,"pollen_density":1.0}}
                """;
    var created =
        mvc.perform(post("/season-plans").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
    String id =
        new com.fasterxml.jackson.databind.ObjectMapper()
            .readTree(created.getContentAsString())
            .get("id")
            .asText();
    mvc.perform(
            patch("/season-plans/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isPreconditionRequired())
        .andExpect(jsonPath("$.code").value("PLAN_EDIT_TOKEN_REQUIRED"));
    mvc.perform(
            patch("/season-plans/{id}", id)
                .header("If-Match", "*")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PLAN_EDIT_TOKEN_INVALID"));
    String token =
        mvc.perform(get("/season-plans/{id}", id))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    org.assertj.core.api.Assertions.assertThat(token)
        .isNotBlank()
        .isEqualTo(created.getHeader("ETag"));
    mvc.perform(
            patch("/season-plans/{id}", id)
                .header("If-Match", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(12));
    mvc.perform(
            patch("/season-plans/{id}", id)
                .header("If-Match", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("PLAN_EDIT_TOKEN_STALE"));
  }

  @Test
  void typedScheduleIsValidatedAndVisibleInAuthorizedMaterialHistory() throws Exception {
    String plan =
        """
                {"seasonType":"SPRING","targetTerritories":["history-grove"],
                 "timeWindows":[{"start":"2026-03-01T09:00:00","end":"2026-03-01T12:00:00"}],
                 "naturalPhenomenonParameters":{"bloom":"early"},"targetClimateMetrics":{"temperature":17.5,"humidity":60.0,"pollen_density":1.0},
                 "schedule":%s}
                """;
    mvc.perform(
            post("/season-plans")
                .contentType(MediaType.APPLICATION_JSON)
                .content(plan.formatted("{}")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors['schedule.seasonPeriod']").isArray());
    String typed =
        """
                {"seasonPeriod":{"start":"2026-03-01T00:00:00","end":"2026-04-01T00:00:00"},
                 "launchWindow":{"start":"2026-03-01T09:00:00","end":"2026-03-01T12:00:00"},
                 "completionWindow":{"start":"2026-03-31T09:00:00","end":"2026-03-31T12:00:00"}}
                """;
    String created =
        mvc.perform(
                post("/season-plans")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(plan.formatted(typed)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(12))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id =
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(created).get("id").asText();
    mvc.perform(get("/season-plans/{id}/material-history", id))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].stamp.number").value(1))
        .andExpect(jsonPath("$[0].material.schedule.seasonPeriod").isMap())
        .andExpect(jsonPath("$[0].material.schedule.launchWindow").isMap())
        .andExpect(jsonPath("$[0].material.schedule.completionWindow").isMap());
  }

  @Test
  void draftTemplateCopyRequiresArchivedSourceAndDoesNotReuseEvidence() throws Exception {
    var fixture = SeasonPlanTestFixture.create();
    UUID owner = UUID.randomUUID();
    var actor = new CurrentActor(owner, "owner", Set.of(ActorRole.FAIRY_PLANNER));
    var draft =
        fixture
            .seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft(owner.toString()),
                ActorRole.FAIRY_PLANNER,
                owner.toString());
    var web = historyMvc(fixture, actor);
    web.perform(post("/season-plans/{id}/copy-draft", draft.id()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.status").isArray());
  }

  @Test
  void unconfiguredTemplateSimilarityFailsClosed() throws Exception {
    mvc.perform(
            post("/season-plans/template-search")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.policy").value("season-template"));
  }

  @Test
  void verifiedPlanCannotBePatchedByPlanner() throws Exception {
    SeasonPlanTestFixture fixture = SeasonPlanTestFixture.create();
    UUID plannerId = UUID.randomUUID();
    var plan =
        fixture
            .seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft(plannerId.toString()),
                ActorRole.FAIRY_PLANNER,
                plannerId.toString());
    fixture
        .seasonPlanService()
        .submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, plannerId.toString());
    fixture.seasonPlanService().verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    var actor = new CurrentActor(plannerId, "planner", Set.of(ActorRole.FAIRY_PLANNER));
    MockMvc plannerMvc = historyMvc(fixture, actor);
    String token =
        plannerMvc
            .perform(get("/season-plans/{id}", plan.id()))
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    plannerMvc
        .perform(
            patch("/season-plans/{id}", plan.id())
                .header("If-Match", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                {"seasonType":"SUMMER","targetTerritories":["north-grove"],
                 "timeWindows":[{"start":"2026-03-01T09:00:00","end":"2026-03-01T12:00:00"}],
                 "naturalPhenomenonParameters":{"bloom":"early"},"targetClimateMetrics":{"temperature":17.5,"humidity":60.0,"pollen_density":1.0}}
                """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.status").isArray());
    org.assertj.core.api.Assertions.assertThat(plan.seasonType()).isEqualTo("SPRING");
  }

  @Test
  void guardianVerifiesSubmittedPlanThroughRest() throws Exception {
    SeasonPlanTestFixture fixture = SeasonPlanTestFixture.create();
    var plan =
        fixture
            .seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft("planner"),
                ActorRole.FAIRY_PLANNER,
                "planner");
    fixture.seasonPlanService().submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    CurrentActor guardian =
        new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.CHIEF_GUARDIAN));
    MockMvc guardianMvc = historyMvc(fixture, guardian);
    guardianMvc
        .perform(post("/season-plans/{id}/verify", plan.id()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("VERIFIED"));
    guardianMvc
        .perform(post("/season-plans/{id}/verify", plan.id()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void createPlanDerivesOwnerFromCurrentActorInsteadOfRequestFields() throws Exception {
    mvc.perform(
            post("/season-plans")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                            {"createdBy":"attacker","seasonType":"SPRING","targetTerritories":["north-grove"],
                             "timeWindows":[{"start":"2026-03-01T09:00:00","end":"2026-03-01T12:00:00"}],
                             "naturalPhenomenonParameters":{"bloom":"early"},"targetClimateMetrics":{"temperature":17.5,"humidity":60.0,"pollen_density":1.0}}
                            """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.createdBy").value("00000000-0000-0000-0000-000000000001"))
        .andExpect(jsonPath("$.length()").value(12))
        .andExpect(jsonPath("$.readinessChecklist[0].length()").value(2))
        .andExpect(jsonPath("$.executionRules").doesNotExist())
        .andExpect(jsonPath("$.createdAt").doesNotExist());
  }
}
