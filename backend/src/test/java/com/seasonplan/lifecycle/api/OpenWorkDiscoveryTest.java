package com.seasonplan.lifecycle.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot.MetricSettings;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot.SeasonRequirements;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@Testcontainers
@Transactional
class OpenWorkDiscoveryTest {
  private static final String OPEN = "/me/tasks/open";
  private static final String OPTIONS = "/season-plans/{id}/task-creation-options";
  private static final String PARTICIPANT = "provisioned-id-not-username";

  @Container
  static final PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:14")
          .withDatabaseName("seasonplan_test")
          .withUsername("seasonplan")
          .withPassword("seasonplan_test")
          .withEnv("DB_RUNTIME_USER", "seasonplan_app")
          .withEnv("DB_RUNTIME_PASSWORD", "runtime-test-only")
          .withCopyFileToContainer(
              MountableFile.forHostPath(
                  Path.of("..", "infrastructure", "postgres", "010-runtime-role.sh")
                      .toAbsolutePath()),
              "/docker-entrypoint-initdb.d/010-runtime-role.sh");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", () -> "seasonplan_app");
    registry.add("spring.datasource.password", () -> "runtime-test-only");
    registry.add("spring.liquibase.user", postgres::getUsername);
    registry.add("spring.liquibase.password", postgres::getPassword);
  }

  @AfterAll
  static void closeApplicationBeforeContainerStops(ConfigurableApplicationContext context) {
    assertThat(postgres.isRunning()).isTrue();
    new TestContextManager(OpenWorkDiscoveryTest.class)
        .getTestContext()
        .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
    assertThat(context.isActive()).isFalse();
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired ObjectMapper mapper;

  @Test
  void ownAndFreeApplyScopeBeforePagingAndExposeOnlyPermittedFacts() throws Exception {
    var participant = account(true, ActorRole.FAIRY_PARTICIPANT, ActorRole.CHIEF_GUARDIAN);
    link(participant);
    UUID approved = plan("APPROVED", "SPRING", null);
    final UUID ready = plan("RITUAL_READY", "SUMMER", null);
    final UUID active = plan("ACTIVE", "WINTER", null);
    UUID peerOnly = task(1, approved, "TODO");
    assignment(peerOnly, "peer", "peer-private", "PROPOSED");
    UUID first = task(2, approved, "READY");
    final UUID proposal = assignment(first, PARTICIPANT, "custom-role", "PROPOSED");
    final UUID confirmed = assignment(first, PARTICIPANT, "other-role", "CONFIRMED");
    assignment(first, PARTICIPANT, "retired-role", "SUPERSEDED");
    assignment(first, "peer", "peer-private", "PROPOSED");
    UUID supersededOnly = task(3, ready, "BLOCKED");
    assignment(supersededOnly, PARTICIPANT, "retired-role", "SUPERSEDED");
    UUID last = task(4, active, "BLOCKED");
    assignment(last, PARTICIPANT, "other-role", "PROPOSED");
    final UUID unassigned = task(5, active, "TODO");
    assignment(task(6, approved, "COMPLETED"), PARTICIPANT, "ignored", "PROPOSED");
    task(7, active, "CANCELLED");
    UUID terminal = plan("COMPLETED", "SPRING", null);
    task(8, terminal, "TODO");
    assignment(task(9, plan("DRAFT", "SPRING", null), "TODO"), PARTICIPANT, "ignored", "PROPOSED");

    var response =
        mvc.perform(
                get(OPEN)
                    .with(user(participant))
                    .param("scope", "OWN")
                    .param("limit", "1")
                    .param("participantId", "peer"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.hasMore").value(true))
            .andExpect(jsonPath("$.items[0].id").value(first.toString()))
            .andExpect(jsonPath("$.items[0].title").value("Public task"))
            .andExpect(jsonPath("$.items[0].status").value("READY"))
            .andExpect(jsonPath("$.items[0].requiredTalent").value("custom-talent"))
            .andExpect(jsonPath("$.items[0].category").value("WEATHER"))
            .andExpect(jsonPath("$.items[0].seasonType").value("SPRING"))
            .andExpect(jsonPath("$.items[0].seasonStatus").value("APPROVED"))
            .andExpect(jsonPath("$.items[0].timeWindow.start").isString())
            .andExpect(jsonPath("$.items[0].timeWindow.end").isString())
            .andExpect(jsonPath("$.items[0].assignments.length()").value(2))
            .andExpect(
                jsonPath("$.items[0].assignments[*].id")
                    .value(
                        org.hamcrest.Matchers.containsInAnyOrder(
                            proposal.toString(), confirmed.toString())))
            .andExpect(
                jsonPath("$.items[0].assignments[*].status")
                    .value(org.hamcrest.Matchers.containsInAnyOrder("PROPOSED", "CONFIRMED")))
            .andReturn()
            .getResponse()
            .getContentAsString();
    var item = mapper.readTree(response).path("items").get(0);
    assertThat(item.fieldNames())
        .toIterable()
        .containsExactlyInAnyOrder(
            "id",
            "title",
            "status",
            "requiredTalent",
            "category",
            "seasonType",
            "seasonStatus",
            "timeWindow",
            "assignments");
    for (var assignment : item.path("assignments")) {
      assertThat(assignment.fieldNames())
          .toIterable()
          .containsExactlyInAnyOrder("id", "role", "status");
    }
    expectPage(participant, "OWN", 1, last, false);
    expectPage(participant, "FREE", 0, supersededOnly, true);
    expectPage(participant, "FREE", 1, unassigned, false);
    mvc.perform(get(OPEN).with(user(participant)).param("scope", "FREE").param("offset", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty())
        .andExpect(jsonPath("$.hasMore").value(false));
  }

  @Test
  void bothScopesRequireEnabledParticipantAndTrustedLinkRegardlessOfOtherRoles() throws Exception {
    var unlinked = account(true, ActorRole.FAIRY_PARTICIPANT, ActorRole.CHIEF_GUARDIAN);
    var disabled = account(false, ActorRole.FAIRY_PARTICIPANT);
    link(disabled);
    var chiefOnly = account(true, ActorRole.CHIEF_GUARDIAN);
    for (String scope : Set.of("OWN", "FREE")) {
      mvc.perform(get(OPEN).param("scope", scope)).andExpect(status().isUnauthorized());
      mvc.perform(get(OPEN).param("scope", scope).with(user(unlinked)))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("PARTICIPANT_REGISTRATION_REQUIRED"));
      mvc.perform(get(OPEN).param("scope", scope).with(user(disabled)))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
      mvc.perform(get(OPEN).param("scope", scope).with(user(chiefOnly)))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void invalidScopeAndPageBoundsAreRejected() throws Exception {
    var participant = account(true, ActorRole.FAIRY_PARTICIPANT);
    link(participant);
    mvc.perform(get(OPEN).with(user(participant))).andExpect(status().isBadRequest());
    mvc.perform(get(OPEN).with(user(participant)).param("scope", "ALL"))
        .andExpect(status().isBadRequest());
    mvc.perform(get(OPEN).with(user(participant)).param("scope", "FREE").param("limit", "101"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.page").isArray());
    mvc.perform(get(OPEN).with(user(participant)).param("scope", "OWN").param("offset", "100001"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.page").isArray());
  }

  @Test
  void optionsUseExactUnionOfPlanPinsAndRequireCreationAccess() throws Exception {
    var coordinator = account(true, ActorRole.TALENT_COORDINATOR);
    var other = account(true, ActorRole.CHIEF_GUARDIAN, ActorRole.FAIRY_PARTICIPANT);
    var disabled = account(false, ActorRole.TALENT_COORDINATOR);
    var plan = plan("APPROVED", "SPRING", pinnedRules());
    mvc.perform(get(OPTIONS, plan)).andExpect(status().isUnauthorized());
    mvc.perform(get(OPTIONS, plan).with(user(other))).andExpect(status().isForbidden());
    mvc.perform(get(OPTIONS, plan).with(user(disabled))).andExpect(status().isForbidden());
    mvc.perform(get(OPTIONS, plan).with(user(coordinator)))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.categories")
                .value(org.hamcrest.Matchers.contains("CUSTOM-SPRING", "CUSTOM-WINTER", "SHARED")))
        .andExpect(jsonPath("$.talents").doesNotExist());
    mvc.perform(get(OPTIONS, plan("DRAFT", "SPRING", pinnedRules())).with(user(coordinator)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.seasonPlanStatus").isArray());
    mvc.perform(get(OPTIONS, plan("APPROVED", "SPRING", null)).with(user(coordinator)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.executionRules").isArray());
    mvc.perform(get(OPTIONS, UUID.randomUUID()).with(user(coordinator)))
        .andExpect(status().isNotFound());
  }

  @Test
  void optionsAreAvailableForTaskEditingWithoutEnablingCreationAfterApproval() throws Exception {
    var coordinator = account(true, ActorRole.TALENT_COORDINATOR);
    for (String phase : Set.of("RITUAL_READY", "ACTIVE")) {
      var plan = plan(phase, "SPRING", pinnedRules());
      mvc.perform(get(OPTIONS, plan).with(user(coordinator)))
          .andExpect(status().isOk())
          .andExpect(
              jsonPath("$.categories")
                  .value(
                      org.hamcrest.Matchers.contains("CUSTOM-SPRING", "CUSTOM-WINTER", "SHARED")));
      mvc.perform(
              post("/season-plans/{id}/tasks", plan)
                  .with(user(coordinator))
                  .with(csrf())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(taskBody("CUSTOM-SPRING")))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors.seasonPlanStatus").isArray());
    }
  }

  @Test
  void supersededOwnProposalReturnsConflictAndIsAbsentAfterRefresh() throws Exception {
    var participant = account(true, ActorRole.FAIRY_PARTICIPANT);
    link(participant);
    var task = task(1, plan("ACTIVE", "SPRING", pinnedRules()), "READY");
    var proposal = assignment(task, PARTICIPANT, "custom-role", "PROPOSED");
    mvc.perform(get(OPEN).with(user(participant)).param("scope", "OWN"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].assignments[0].id").value(proposal.toString()));

    jdbc.update("update fairy_assignments set status = 'SUPERSEDED' where id = ?", proposal);

    mvc.perform(
            post("/tasks/{task}/assignments/{assignment}/confirm", task, proposal)
                .with(user(participant))
                .with(csrf()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ASSIGNMENT_SUPERSEDED"));
    mvc.perform(get(OPEN).with(user(participant)).param("scope", "OWN"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
  }

  @Test
  void pinnedCrossSeasonCategoryAllowsFreeTalentAndRoleButUnpinnedCategoryIsRejected()
      throws Exception {
    var coordinator = account(true, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, ActorRole.FAIRY_PARTICIPANT);
    link(participant);
    UUID plan = plan("APPROVED", "SPRING", pinnedRules());
    var task =
        UUID.fromString(
            mapper
                .readTree(
                    mvc.perform(
                            post("/season-plans/{id}/tasks", plan)
                                .with(user(coordinator))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(taskBody("CUSTOM-WINTER")))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.requiredTalent").value("custom-talent"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString())
                .path("id")
                .asText());
    var assignment =
        UUID.fromString(
            mapper
                .readTree(
                    mvc.perform(
                            post("/tasks/{id}/assignments", task)
                                .with(user(coordinator))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(assignmentBody()))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.role").value("custom-role"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString())
                .path("id")
                .asText());
    mvc.perform(
            post("/tasks/{task}/assignments/{assignment}/confirm", task, assignment)
                .with(user(participant)))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/tasks/{task}/assignments/{assignment}/confirm", task, assignment)
                .with(user(participant))
                .with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CONFIRMED"));
    mvc.perform(
            post("/season-plans/{id}/tasks", plan)
                .with(user(coordinator))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(taskBody("WEATHER")))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.category").isArray());
  }

  private LocalUserDetails account(boolean enabled, ActorRole... roles) {
    UUID id = UUID.randomUUID();
    String username = "work-test-" + id;
    jdbc.update(
        "insert into users(id, username, display_name, enabled) values (?, ?, 'Test', ?)",
        id,
        username,
        enabled);
    return new LocalUserDetails(id, username, "Test", "unused", true, false, Set.of(roles));
  }

  private void link(LocalUserDetails principal) {
    jdbc.update(
        "insert into work_participant_accounts (participant_id, account_id) values (?, ?)",
        PARTICIPANT,
        principal.userId());
  }

  private UUID plan(String status, String season, String snapshot) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        insert into season_plans (id, season_type, status, natural_phenomenon_parameters,
          target_climate_metrics, created_by, updated_by, execution_rules)
        values (?, ?, ?, '{}', '{}', 'private-creator', 'private-editor', cast(? as jsonb))
        """,
        id,
        season,
        status,
        snapshot);
    return id;
  }

  private UUID task(int index, UUID plan, String status) {
    UUID id = new UUID(0, index);
    jdbc.update(
        """
        insert into magic_tasks (id, season_plan_id, title, description, required_talent, starts_at,
          ends_at, status, category, created_by, updated_by)
        values (?, ?, 'Public task', 'Private description', 'custom-talent', '2030-01-01Z',
          '2030-01-02Z', ?, 'WEATHER', 'private-creator', 'private-editor')
        """,
        id,
        plan,
        status);
    return id;
  }

  private UUID assignment(UUID task, String fairy, String role, String status) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        insert into fairy_assignments (id, magic_task_id, fairy_id, role, talent, status,
          confirmed_at, created_by, updated_by)
        values (?, ?, ?, ?, 'custom-talent', ?, case when ? = 'CONFIRMED' then now() end,
          'private-creator', 'private-editor')
        """,
        id,
        task,
        fairy,
        role,
        status,
        status);
    return id;
  }

  private void expectPage(LocalUserDetails actor, String scope, int offset, UUID id, boolean more)
      throws Exception {
    var result =
        mvc.perform(
                get(OPEN)
                    .with(user(actor))
                    .param("scope", scope)
                    .param("limit", "1")
                    .param("offset", String.valueOf(offset)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].id").value(id.toString()))
            .andExpect(jsonPath("$.hasMore").value(more));
    if (scope.equals("FREE")) {
      result.andExpect(jsonPath("$.items[0].assignments").isEmpty());
    }
  }

  private String pinnedRules() throws Exception {
    var metrics = new HashMap<String, MetricSettings>();
    for (var metric : MetricDefinition.requiredPlanMetrics()) {
      metrics.put(metric.key(), new MetricSettings(BigDecimal.ONE, "test", 60));
    }
    return mapper.writeValueAsString(
        new ExecutionRuleSnapshot(
            "test-pins",
            metrics,
            Set.of("test-event"),
            Map.of(
                "SPRING", new SeasonRequirements(Set.of("CUSTOM-SPRING", "SHARED"), Set.of("lead")),
                "SUMMER", new SeasonRequirements(Set.of("SHARED"), Set.of("lead")),
                "AUTUMN", new SeasonRequirements(Set.of("SHARED"), Set.of("lead")),
                "WINTER", new SeasonRequirements(Set.of("CUSTOM-WINTER"), Set.of("lead"))),
            "test-pins"));
  }

  private String assignmentBody() {
    String body =
        """
        {"fairyId":"%s","role":"custom-role","talent":"custom-talent","status":"PROPOSED"}
        """;
    return body.formatted(PARTICIPANT);
  }

  private String taskBody(String category) {
    String body =
        """
        {"title":"Test","requiredTalent":"custom-talent","category":"%s","status":"TODO",
         "timeWindow":{"start":"2032-01-01T10:00:00","end":"2032-01-01T11:00:00"}}
        """;
    return body.formatted(category);
  }
}
