package com.seasonplan.security.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LocalUserAdministration;
import com.seasonplan.identity.api.UserAdministrationException;
import com.seasonplan.identity.application.port.AccountTransaction;
import com.seasonplan.identity.application.port.UserAccountRepository;
import com.seasonplan.identity.domain.ManagedUser;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.annotation.DirtiesContext(
    classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@Testcontainers
class PostgresAccountAdministrationTest {
  /** Close workers and datasource before the Testcontainers afterAll callback stops PostgreSQL. */
  @org.junit.jupiter.api.AfterAll
  static void closeApplicationBeforeContainerStops(
      org.springframework.context.ConfigurableApplicationContext context) {
    assertThat(postgres.isRunning()).isTrue();
    // Evict through Spring so later test listeners do not access a closed cached context.
    new org.springframework.test.context.TestContextManager(PostgresAccountAdministrationTest.class)
        .getTestContext()
        .markApplicationContextDirty(
            org.springframework.test.annotation.DirtiesContext.HierarchyMode.EXHAUSTIVE);
    assertThat(context.isActive()).isFalse();
  }

  @Container
  static final PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:14")
          .withDatabaseName("seasonplan_test")
          .withUsername("seasonplan")
          .withPassword("seasonplan_test")
          .withEnv("DB_RUNTIME_USER", "seasonplan_app")
          .withEnv("DB_RUNTIME_PASSWORD", "runtime-test-only")
          .withCopyFileToContainer(
              org.testcontainers.utility.MountableFile.forHostPath(
                  java.nio.file.Path.of("..", "infrastructure", "postgres", "010-runtime-role.sh")
                      .toAbsolutePath()),
              "/docker-entrypoint-initdb.d/010-runtime-role.sh");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", () -> "seasonplan_app");
    registry.add("spring.datasource.password", () -> "runtime-test-only");
    registry.add("spring.liquibase.user", postgres::getUsername);
    registry.add("spring.liquibase.password", postgres::getPassword);
    registry.add("seasonplan.incident-rules.version", () -> "draft-test-v1");
    for (var type : com.seasonplan.response.domain.MagicIncident.Type.values()) {
      registry.add("seasonplan.incident-rules.severity." + type.name(), () -> "HIGH");
    }
    registry.add("seasonplan.execution-rules.version", () -> "draft-test-v1");
    registry.add("seasonplan.execution-rules.required-events", () -> "LAUNCH_VALIDATED");
    for (String metric : java.util.List.of("temperature", "humidity", "pollen_density")) {
      registry.add("seasonplan.execution-rules.metrics." + metric + ".tolerance", () -> "2");
      registry.add("seasonplan.execution-rules.metrics." + metric + ".owner", () -> "test-owner");
      registry.add(
          "seasonplan.execution-rules.metrics." + metric + ".response-seconds", () -> "3600");
    }
  }

  @Autowired LocalUserAdministration service;
  @Autowired UserAccountRepository accounts;
  @Autowired AccountTransaction transaction;
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mvc;
  @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
  @Autowired com.seasonplan.season.application.SeasonPlanService planning;
  @Autowired com.seasonplan.pollen.api.PollenOperations pollen;
  @Autowired com.seasonplan.pollen.application.port.PollenTreeClient provider;
  @Autowired com.seasonplan.season.api.CommandTransaction seasonCommands;

  @org.springframework.boot.test.mock.mockito.SpyBean
  com.seasonplan.season.api.ResourceEvidenceSource resources;

  private final CurrentActor admin =
      new CurrentActor(UUID.randomUUID(), "test-admin", Set.of(), true);

  @Test
  void listReturnsBoundedAccountStateAndRolesWithoutCredentials() throws Exception {
    var first = createUser("a-list-");
    var second = createUser("b-list-");
    jdbc.update("update users set enabled = false where id = ?", first.id());
    mvc.perform(get("/admin/users?limit=1").with(user(adminPrincipal())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasMore").value(true))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(first.id().toString()))
        .andExpect(jsonPath("$.items[0].username").value(first.username()))
        .andExpect(jsonPath("$.items[0].displayName").value("Test account"))
        .andExpect(jsonPath("$.items[0].enabled").value(false))
        .andExpect(jsonPath("$.items[0].administrator").value(false))
        .andExpect(jsonPath("$.items[0].roles[0]").value("FAIRY_PARTICIPANT"))
        .andExpect(jsonPath("$.items[0].password").doesNotExist())
        .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist());
    mvc.perform(get("/admin/users?limit=1&offset=1").with(user(adminPrincipal())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(second.id().toString()));
  }

  @Test
  void deactivationPreservesHistoryRejectsSignInAndBlocksPriorSession() throws Exception {
    var target = createUser("u-disable-");
    UUID task = task();
    linkParticipant(target.id());
    UUID assignment = assign(task, target.id());
    jdbc.update("update fairy_assignments set status = 'SUPERSEDED' where id = ?", assignment);

    var login =
        mvc.perform(
                post("/auth/login")
                    .with(csrf())
                    .param("username", target.username())
                    .param("password", "test-password"))
            .andExpect(status().isOk())
            .andReturn();
    var session = login.getResponse().getCookie("SESSION");
    assertThat(session).isNotNull();
    mvc.perform(get("/auth/me").cookie(session)).andExpect(status().isOk());

    final var principal = adminPrincipal();
    mvc.perform(deactivation(target.id()).with(user(principal))).andExpect(status().isNoContent());
    mvc.perform(deactivation(target.id()).with(user(principal))).andExpect(status().isNoContent());
    mvc.perform(get("/auth/me").cookie(session)).andExpect(status().isForbidden());
    mvc.perform(
            post("/auth/login")
                .with(csrf())
                .param("username", target.username())
                .param("password", "test-password"))
        .andExpect(status().isUnauthorized());

    assertThat(
            jdbc.queryForObject(
                "select enabled from users where id = ?", Boolean.class, target.id()))
        .isFalse();
    for (String table : new String[] {"local_credentials", "user_roles"}) {
      assertThat(
              jdbc.queryForObject(
                  "select count(*) from " + table + " where user_id = ?",
                  Integer.class,
                  target.id()))
          .isEqualTo(1);
    }
    assertThat(
            jdbc.queryForObject(
                "select status from fairy_assignments where id = ?", String.class, assignment))
        .isEqualTo("SUPERSEDED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where action = 'USER_ACCOUNT_DEACTIVATED' "
                    + "and actor_id = ? and object_id = ? and season_plan_id is null "
                    + "and payload_hash is not null",
                Integer.class,
                principal.userId().toString(),
                target.id().toString()))
        .isEqualTo(1);
    assertThatThrownBy(() -> assign(task, target.id()))
        .isInstanceOf(DataIntegrityViolationException.class);
    UUID plan = plan();
    assertThatThrownBy(() -> correction(plan, target.id(), "OPEN"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void deactivationRejectsUnresolvedAssignmentsAndCorrectionsSeparately() throws Exception {
    var target = createUser("u-unresolved-");
    var principal = adminPrincipal();
    UUID task = task();
    linkParticipant(target.id());
    assign(task, target.id());
    mvc.perform(deactivation(target.id()).with(user(principal)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACCOUNT_HAS_UNRESOLVED_ASSIGNMENTS"));
    jdbc.update("update magic_tasks set status = 'CANCELLED' where id = ?", task);
    correction(plan(), target.id(), "IN_PROGRESS");
    mvc.perform(deactivation(target.id()).with(user(principal)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACCOUNT_HAS_UNRESOLVED_CORRECTIONS"));
    assertThat(
            jdbc.queryForObject(
                "select enabled from users where id = ?", Boolean.class, target.id()))
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"DRAFT", "SUBMITTED", "VERIFIED"})
  void deactivationRejectsAccountsThatOwnPlansStillInReview(String planStatus) throws Exception {
    var target = createUser("u-plan-owner-");
    plan(planStatus, target.id().toString());

    mvc.perform(deactivation(target.id()).with(user(adminPrincipal())))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACCOUNT_HAS_UNRESOLVED_PLANS"));
    assertThat(
            jdbc.queryForObject(
                "select enabled from users where id = ?", Boolean.class, target.id()))
        .isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"COMPLETED", "ARCHIVED"})
  void unfinishedAssignmentAndHistoricalAuthorshipDoNotBlockDeactivation(String planStatus)
      throws Exception {
    var target = createUser("u-historical-");
    UUID season = plan("ACTIVE", target.id().toString());
    UUID task = task(season);
    linkParticipant(target.id());
    final UUID assignment = assign(task, target.id());
    jdbc.update("update season_plans set status = ? where id = ?", planStatus, season);

    mvc.perform(deactivation(target.id()).with(user(adminPrincipal())))
        .andExpect(status().isNoContent());
    assertThat(
            jdbc.queryForObject("select status from magic_tasks where id = ?", String.class, task))
        .isEqualTo("TODO");
    assertThat(
            jdbc.queryForObject(
                "select status from fairy_assignments where id = ?", String.class, assignment))
        .isEqualTo("PROPOSED");
  }

  @Test
  void draftCreationNeedsCreatorAccountLock() throws Exception {
    var target = createUser("u-draft-lock-");
    try (var connection = java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
      connection.setAutoCommit(false);
      try (var lock = connection.prepareStatement("select id from users where id = ? for update")) {
        lock.setObject(1, target.id());
        lock.execute();
        assertThatCreationNeedsAccountLock(() -> plan("DRAFT", target.id().toString()));
      } finally {
        connection.rollback();
      }
    }
  }

  @Test
  void draftCreationRejectsCreatorAfterDeactivation() throws Exception {
    var target = createUser("u-disabled-creator-");
    mvc.perform(deactivation(target.id()).with(user(adminPrincipal())))
        .andExpect(status().isNoContent());
    assertThatThrownBy(() -> plan("DRAFT", target.id().toString()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("season plan creator account is disabled");
  }

  @Test
  void protectsSystemAdministratorAndReportsMissingAccount() throws Exception {
    var principal = adminPrincipal();
    mvc.perform(deactivation(principal.userId()).with(user(principal)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACCOUNT_PROTECTED"));
    mvc.perform(
            deactivation(principal.userId())
                .with(
                    user(
                        new LocalUserDetails(
                            createUser("u-other-").id(),
                            "other",
                            "Other",
                            "unused",
                            true,
                            true,
                            Set.of()))))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ACCOUNT_PROTECTED"));
    mvc.perform(deactivation(UUID.randomUUID()).with(user(principal)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
  }

  @Test
  void persistenceRejectsBothTypesOfNewWorkForDisabledAccount() {
    var target = createUser("u-disabled-");
    linkParticipant(target.id());
    jdbc.update("update users set enabled = false where id = ?", target.id());
    UUID task = task();
    UUID plan = plan();
    assertThatThrownBy(() -> assign(task, target.id()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("linked account is disabled");
    assertThatThrownBy(() -> correction(plan, target.id(), "OPEN"))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("linked account is disabled");
  }

  @Test
  void creationOfBothWorkTypesWaitsForTheAccountLock() throws Exception {
    var target = createUser("u-lock-");
    linkParticipant(target.id());
    UUID task = task();
    UUID plan = plan();
    try (var connection = java.util.Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
      connection.setAutoCommit(false);
      try (var lock = connection.prepareStatement("select id from users where id = ? for update")) {
        lock.setObject(1, target.id());
        lock.execute();
        assertThatCreationNeedsAccountLock(() -> assign(task, target.id()));
        assertThatCreationNeedsAccountLock(() -> correction(plan, target.id(), "OPEN"));
      } finally {
        connection.rollback();
      }
    }
  }

  private void assertThatCreationNeedsAccountLock(Runnable create) {
    assertThatThrownBy(
            () ->
                transaction.execute(
                    () -> {
                      jdbc.execute("set local lock_timeout = '300ms'");
                      create.run();
                      return null;
                    }))
        .rootCause()
        .isInstanceOfSatisfying(
            SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("55P03"));
  }

  @Test
  void outerFailureRollsBackDeactivationAndAuditTogether() {
    final var principal = adminPrincipal();
    var target = createUser("u-rollback-");
    assertThatThrownBy(
            () ->
                transaction.execute(
                    () -> {
                      try {
                        mvc.perform(deactivation(target.id()).with(user(principal)))
                            .andExpect(status().isNoContent());
                      } catch (Exception error) {
                        throw new AssertionError(error);
                      }
                      assertThat(
                              jdbc.queryForObject(
                                  "select enabled from users where id = ?",
                                  Boolean.class,
                                  target.id()))
                          .isFalse();
                      throw new IllegalStateException("rollback after deactivation");
                    }))
        .hasMessage("rollback after deactivation");
    assertThat(
            jdbc.queryForObject(
                "select enabled from users where id = ?", Boolean.class, target.id()))
        .isTrue();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where object_id = ?",
                Integer.class,
                target.id().toString()))
        .isZero();
  }

  @Test
  void deletingDraftPreservesHistoryAndReleasesCreatorDeactivationGuard() throws Exception {
    var planner = plannerPrincipal();
    UUID draft = plan("DRAFT", planner.userId().toString());
    String token = editToken(draft);
    var jobs = new com.seasonplan.monitoring.adapter.out.persistence.JdbcMetricImportJobs(jdbc);
    UUID sourceJob = UUID.randomUUID();
    var now = java.time.Instant.now();
    jobs.ensure(sourceJob, draft, "draft-test", 60, 10, now);
    mvc.perform(delete("/season-plans/{id}", draft).with(user(planner)).header("If-Match", token))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    mvc.perform(delete("/season-plans/{id}", draft).with(user(planner)).with(csrf()))
        .andExpect(status().isPreconditionRequired())
        .andExpect(jsonPath("$.code").value("PLAN_EDIT_TOKEN_REQUIRED"));
    mvc.perform(deleteDraft(draft, "W/" + token).with(user(planner)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("PLAN_EDIT_TOKEN_INVALID"));
    mvc.perform(deleteDraft(draft, token).with(user(adminPrincipal())))
        .andExpect(status().isForbidden());
    mvc.perform(deleteDraft(draft, token).with(user(plannerPrincipal())))
        .andExpect(status().isForbidden());
    mvc.perform(deleteDraft(draft, "\"" + UUID.randomUUID() + "\"").with(user(planner)))
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("PLAN_EDIT_TOKEN_STALE"));
    mvc.perform(deleteDraft(draft, token).with(user(planner))).andExpect(status().isNoContent());
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, draft))
        .isEqualTo("DRAFT");
    assertThat(
            jdbc.queryForObject(
                "select deleted_at is not null from season_plans where id = ?",
                Boolean.class,
                draft))
        .isTrue();
    assertThat(jobs.claim(now.plusSeconds(60))).isEmpty();
    assertThat(jobs.get(sourceJob).planId()).isEqualTo(draft);
    mvc.perform(post("/season-plans/{id}/submit", draft).with(user(planner)).with(csrf()))
        .andExpect(status().isNotFound());
    mvc.perform(get("/season-plans/{id}/ritual-sessions", draft).with(user(planner)))
        .andExpect(status().isNotFound());
    mvc.perform(get("/season-plans/{id}", draft).with(user(planner)))
        .andExpect(status().isNotFound());
    mvc.perform(get("/season-plans/search?q=" + draft).with(user(planner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(get("/season-plans/{id}/review-history", draft).with(user(planner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].action").value("SEASON_PLAN_DELETED"));
    mvc.perform(deactivation(planner.userId()).with(user(adminPrincipal())))
        .andExpect(status().isNoContent());
  }

  @Test
  void deletedDraftCannotStartReservationWork() throws Exception {
    var planner = plannerPrincipal();
    var draft = createDraft(planner);
    mvc.perform(deleteDraft(draft.id(), editToken(draft.id())).with(user(planner)))
        .andExpect(status().isNoContent());
    assertThatThrownBy(
            () -> pollen.requestReservation(draft.id(), 1, ActorRole.POLLEN_GUARDIAN, "guardian"))
        .isInstanceOf(com.seasonplan.shared.application.NotFoundException.class);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from pollen_operations where season_plan_id = ?",
                Integer.class,
                draft.id()))
        .isZero();
  }

  @Test
  void deletionBlocksSubmittedAndDraftWithUnresolvedReservation() throws Exception {
    var planner = plannerPrincipal();
    UUID submitted = plan("SUBMITTED", planner.userId().toString());
    mvc.perform(deleteDraft(submitted, editToken(submitted)).with(user(planner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_NOT_DRAFT"));
    var draft = createDraft(planner);
    UUID operation = UUID.randomUUID();
    jdbc.update(
        """
        insert into pollen_operations (id, season_plan_id, material_revision, payload, state, created_at)
        values (?, ?, ?, jsonb_build_object('planId', ?::uuid, 'materialRevision', ?::bigint,
          'kind', 'REQUEST', 'amount', 1), 'UNKNOWN', now())
        """,
        operation,
        draft.id(),
        draft.materialRevision(),
        draft.id(),
        draft.materialRevision());
    mvc.perform(deleteDraft(draft.id(), editToken(draft.id())).with(user(planner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_POLLEN_PENDING"));
  }

  @Test
  void deletionBlocksUnresolvedConsumptionAndActiveWork() throws Exception {
    var planner = plannerPrincipal();
    var draft = createDraft(planner);
    UUID operation = UUID.randomUUID();
    jdbc.update(
        """
        insert into pollen_consumption_operations (id, season_plan_id, material_revision, intent, state)
        values (?, ?, ?, jsonb_build_object('id', ?::uuid, 'planId', ?::uuid,
          'materialRevision', ?::bigint, 'clientKey', ?::uuid, 'amount', 1, 'actorId', 'guardian',
          'createdAt', now()::text, 'state', 'UNKNOWN'), 'UNKNOWN')
        """,
        operation,
        draft.id(),
        draft.materialRevision(),
        operation,
        draft.id(),
        draft.materialRevision(),
        UUID.randomUUID());
    mvc.perform(deleteDraft(draft.id(), editToken(draft.id())).with(user(planner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_POLLEN_PENDING"));
    UUID anotherDraft = plan("DRAFT", planner.userId().toString());
    task(anotherDraft);
    mvc.perform(deleteDraft(anotherDraft, editToken(anotherDraft)).with(user(planner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_DEPENDENCIES_ACTIVE"));
  }

  @Test
  void deletionFindsOlderProviderPendingReservationBehindLatestRejectionWithoutLocalRows()
      throws Exception {
    var planner = plannerPrincipal();
    UUID draft = createDraft(planner).id();
    final var older = provider.requestReservation(draft, UUID.randomUUID(), 1, "guardian");
    var newer = provider.requestReservation(draft, UUID.randomUUID(), 1, "guardian");
    provider.rejectReservation(newer.id(), "Rejected", "guardian");
    assertThat(provider.findLatestBySeasonPlanId(draft).orElseThrow().id()).isEqualTo(newer.id());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from pollen_operations where season_plan_id = ?",
                Integer.class,
                draft))
        .isZero();
    String token = editToken(draft);
    mvc.perform(deleteDraft(draft, token).with(user(planner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_POLLEN_ACTIVE"));
    assertThat(editToken(draft)).isEqualTo(token);
    assertThat(deletionAuditCount(draft)).isZero();
    provider.rejectReservation(older.id(), "Rejected", "guardian");
    mvc.perform(deleteDraft(draft, token).with(user(planner))).andExpect(status().isNoContent());
  }

  @Test
  void deletionFailsClosedWithoutTrustworthyProviderReads() throws Exception {
    var planner = plannerPrincipal();
    UUID draft = plan("DRAFT", planner.userId().toString());
    String token = editToken(draft);
    org.mockito.Mockito.doReturn(java.util.Optional.empty()).when(resources).latestFor(draft);
    org.mockito.Mockito.doThrow(
            new com.seasonplan.pollen.api.PollenTreeUnavailableException(
                "authoritative lookup unavailable"))
        .when(resources)
        .confirmedFor(draft);
    mvc.perform(deleteDraft(draft, token).with(user(planner)))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_EVIDENCE_UNAVAILABLE"));
    assertThat(editToken(draft)).isEqualTo(token);
    assertThat(deletionAuditCount(draft)).isZero();
    var confirmation =
        new com.seasonplan.season.api.ResourceEvidenceSource.Reservation(
            UUID.randomUUID(),
            draft,
            com.seasonplan.season.api.ResourceEvidenceSource.Status.CONFIRMED,
            null,
            null,
            false);
    org.mockito.Mockito.doReturn(java.util.Optional.of(confirmation))
        .when(resources)
        .confirmedFor(draft);
    mvc.perform(deleteDraft(draft, token).with(user(planner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_POLLEN_ACTIVE"));
    org.mockito.Mockito.doReturn(java.util.Optional.empty()).when(resources).confirmedFor(draft);
    org.mockito.Mockito.doReturn(java.util.Optional.empty())
        .when(resources)
        .draftDeletionClearance(draft);
    mvc.perform(deleteDraft(draft, token).with(user(planner)))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_EVIDENCE_UNAVAILABLE"));
    assertThat(editToken(draft)).isEqualTo(token);
    assertThat(deletionAuditCount(draft)).isZero();
    org.mockito.Mockito.doCallRealMethod().when(resources).draftDeletionClearance(draft);
    mvc.perform(deleteDraft(draft, token).with(user(planner))).andExpect(status().isNoContent());
  }

  @Test
  void deleteAndSaveCompareVersionUnderTheSamePlanLock() throws Exception {
    var planner = plannerPrincipal();
    var draft = createDraft(planner);
    String token = editToken(draft.id());
    var worker = java.util.concurrent.Executors.newSingleThreadExecutor();
    try {
      var response =
          seasonCommands
              .execute(
                  draft.id(),
                  () -> {
                    var pending =
                        worker.submit(
                            () ->
                                mvc.perform(deleteDraft(draft.id(), token).with(user(planner)))
                                    .andReturn()
                                    .getResponse());
                    assertThatThrownBy(
                            () -> pending.get(500, java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
                    planning.updateDraft(
                        draft.id(),
                        draft.editVersion(),
                        com.seasonplan.lifecycle.service.SeasonPlanTestFixture.validPlanDraft(
                            "planner"),
                        ActorRole.FAIRY_PLANNER,
                        planner.userId().toString());
                    return pending;
                  })
              .get(20, java.util.concurrent.TimeUnit.SECONDS);
      assertThat(response.getStatus()).isEqualTo(412);
      assertThat(response.getContentAsString()).contains("PLAN_EDIT_TOKEN_STALE");
      assertThat(deletionAuditCount(draft.id())).isZero();
    } finally {
      worker.shutdownNow();
    }
  }

  @Test
  void tombstoneIsAnImmutableDraftMarkerUnderRuntimeRole() {
    var planner = plannerPrincipal();
    UUID draft = plan("DRAFT", planner.userId().toString());
    assertThat(
            jdbc.queryForObject(
                "select deleted_at is null from season_plans where id = ?", Boolean.class, draft))
        .isTrue();
    assertThatThrownBy(() -> jdbc.update("delete from season_plans where id=?", draft))
        .rootCause()
        .isInstanceOfSatisfying(
            SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("42501"));
    UUID submitted = plan("SUBMITTED", planner.userId().toString());
    assertThatThrownBy(
            () -> jdbc.update("update season_plans set deleted_at=now() where id=?", submitted))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void returnedDraftWithRejectedReservationCanBeDeletedAndRollsBackWithAudit() throws Exception {
    var planner = plannerPrincipal();
    var draft = createDraft(planner);
    String creator = planner.userId().toString();
    planning.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, creator);
    planning.returnForRevision(draft.id(), "Revise it", ActorRole.CHIEF_GUARDIAN, "chief");
    var reserve = pollen.requestReservation(draft.id(), 1, ActorRole.POLLEN_GUARDIAN, "guardian");
    var token = editToken(draft.id());
    mvc.perform(deleteDraft(draft.id(), token).with(user(planner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PLAN_DELETE_POLLEN_ACTIVE"));
    pollen.rejectReservation(reserve.id(), "Denied", ActorRole.POLLEN_GUARDIAN, "guardian");
    var rollback = new org.springframework.transaction.support.TransactionTemplate(transactions);
    rollback.executeWithoutResult(
        state -> {
          try {
            mvc.perform(deleteDraft(draft.id(), token).with(user(planner)))
                .andExpect(status().isNoContent());
          } catch (Exception error) {
            throw new IllegalStateException(error);
          }
          state.setRollbackOnly();
        });
    assertThat(editToken(draft.id())).isEqualTo(token);
    assertThat(deletionAuditCount(draft.id())).isZero();
    mvc.perform(deleteDraft(draft.id(), token).with(user(planner)))
        .andExpect(status().isNoContent());
    assertThat(deletionAuditCount(draft.id())).isOne();
    mvc.perform(get("/season-plans/{id}/material-history/page", draft.id()).with(user(planner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1));
    mvc.perform(deleteDraft(draft.id(), token).with(user(planner)))
        .andExpect(status().isNotFound());
  }

  private int deletionAuditCount(UUID planId) {
    return jdbc.queryForObject(
        "select count(*) from audit_log_entries where season_plan_id=? and action=?",
        Integer.class,
        planId,
        "SEASON_PLAN_DELETED");
  }

  private com.seasonplan.season.domain.SeasonPlan createDraft(LocalUserDetails planner) {
    return planning.createDraft(
        com.seasonplan.lifecycle.service.SeasonPlanTestFixture.validPlanDraft("planner"),
        ActorRole.FAIRY_PLANNER,
        planner.userId().toString());
  }

  private LocalUserDetails plannerPrincipal() {
    var planner =
        service.createUser(
            admin,
            new LocalUserAdministration.CreateUserCommand(
                "u-draft-" + UUID.randomUUID(),
                "Test planner",
                "test-password",
                Set.of(ActorRole.FAIRY_PLANNER)));
    return new LocalUserDetails(
        planner.id(),
        planner.username(),
        "Test planner",
        "unused",
        true,
        false,
        Set.of(ActorRole.FAIRY_PLANNER));
  }

  private String editToken(UUID planId) {
    return "\""
        + jdbc.queryForObject(
            "select edit_version from season_plans where id = ?", UUID.class, planId)
        + "\"";
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder deleteDraft(
      UUID draft, String token) {
    return delete("/season-plans/{id}", draft).with(csrf()).header("If-Match", token);
  }

  private ManagedUser createUser(String prefix) {
    return service.createUser(
        admin,
        new LocalUserAdministration.CreateUserCommand(
            prefix + UUID.randomUUID(),
            "Test account",
            "test-password",
            Set.of(ActorRole.FAIRY_PARTICIPANT)));
  }

  private LocalUserDetails adminPrincipal() {
    service.createInitialSystemAdministrator("test-admin", "Administrator", "admin-password");
    UUID id = jdbc.queryForObject("select id from users where system_admin", UUID.class);
    return new LocalUserDetails(id, "test-admin", "Administrator", "unused", true, true, Set.of());
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder deactivation(
      UUID id) {
    return post("/admin/users/{id}/deactivate", id)
        .with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"confirmed\":true}");
  }

  private UUID plan() {
    return plan("DRAFT", "test");
  }

  private UUID plan(String status, String creator) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        insert into season_plans (id, season_type, status, natural_phenomenon_parameters,
          target_climate_metrics, created_by, updated_by)
        values (?, 'SPRING', ?, '{}', '{}', ?, ?)
        """,
        id,
        status,
        creator,
        creator);
    return id;
  }

  private UUID task() {
    return task(plan());
  }

  private UUID task(UUID plan) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        insert into magic_tasks (id, season_plan_id, title, required_talent, starts_at, ends_at,
          status, category, created_by, updated_by)
        values (?, ?, 'Task', 'water', '2000-01-01Z', '2000-01-02Z', 'TODO', 'WATER', 'test', 'test')
        """,
        id,
        plan);
    return id;
  }

  private void linkParticipant(UUID id) {
    jdbc.update(
        "insert into work_participant_accounts (participant_id, account_id) values (?, ?)",
        id.toString(),
        id);
  }

  private UUID assign(UUID task, UUID participant) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        insert into fairy_assignments (id, magic_task_id, fairy_id, role, talent, status,
          created_by, updated_by)
        values (?, ?, ?, 'role', 'water', 'PROPOSED', 'test', 'test')
        """,
        id,
        task,
        participant.toString());
    return id;
  }

  private void correction(UUID plan, UUID account, String status) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        insert into correction_actions (id, season_plan_id, deduplication_key, description,
          assigned_to, due_at, status, canonical)
        values (?, ?, ?, 'Correction', ?, '2000-01-01Z', ?, true)
        """,
        id,
        plan,
        id.toString(),
        account.toString(),
        status);
  }

  @Test
  void applicationUsesRestrictedRuntimeAndSeparateLiquibaseOwner() {
    assertThat(jdbc.queryForObject("select current_user", String.class))
        .isEqualTo("seasonplan_app");
    assertThat(
            jdbc.queryForObject(
                "select pg_has_role(current_user, 'seasonplan', 'MEMBER')", Boolean.class))
        .isFalse();
    assertThat(
            jdbc.queryForObject(
                "select tableowner from pg_tables where schemaname = 'public' and "
                    + "tablename = 'audit_log_entries'",
                String.class))
        .isEqualTo("seasonplan");
  }

  @Test
  void duplicateAndStalePasswordsLeaveExistingCredentialsUnchanged() {
    var admin = new CurrentActor(UUID.randomUUID(), "admin", Set.of(), true);
    String suffix = UUID.randomUUID().toString();
    var first =
        service.createUser(
            admin,
            new LocalUserAdministration.CreateUserCommand(
                "u" + suffix, "First", "first-password", Set.of(ActorRole.FAIRY_PLANNER)));
    var second =
        service.createUser(
            admin,
            new LocalUserAdministration.CreateUserCommand(
                "v" + suffix, "Second", "other-password", Set.of(ActorRole.TALENT_COORDINATOR)));
    var actor = new CurrentActor(first.id(), first.username(), first.roles());
    String hash =
        jdbc.queryForObject(
            "select password_hash from local_credentials where user_id = ?",
            String.class,
            first.id());
    assertThatThrownBy(
            () ->
                service.updateOwnCredentials(
                    actor,
                    new LocalUserAdministration.CredentialChangeCommand(
                        "first-password", second.username(), "replacement-password")))
        .isInstanceOf(UserAdministrationException.class)
        .satisfies(
            error ->
                assertThat(((UserAdministrationException) error).kind())
                    .isEqualTo(UserAdministrationException.Kind.DUPLICATE_USERNAME));
    assertThat(
            jdbc.queryForObject(
                "select password_hash from local_credentials where user_id = ?",
                String.class,
                first.id()))
        .isEqualTo(hash);
    assertThat(
            jdbc.queryForObject(
                "select username from users where id = ?", String.class, first.id()))
        .isEqualTo(first.username());
    service.updateOwnCredentials(
        actor,
        new LocalUserAdministration.CredentialChangeCommand(
            "first-password", first.username(), "replacement-password"));
    assertThatThrownBy(
            () ->
                service.updateOwnCredentials(
                    actor,
                    new LocalUserAdministration.CredentialChangeCommand(
                        "first-password", first.username(), "another-password")))
        .isInstanceOf(UserAdministrationException.class)
        .satisfies(
            error ->
                assertThat(((UserAdministrationException) error).kind())
                    .isEqualTo(UserAdministrationException.Kind.INVALID_CURRENT_PASSWORD));
  }

  @Test
  void laterFailureRollsBackUserCredentialAndRolesTogether() {
    UUID id = UUID.randomUUID();
    assertThatThrownBy(
            () ->
                transaction.execute(
                    () -> {
                      accounts.insert(
                          id,
                          "u" + id,
                          "User",
                          false,
                          Set.of(ActorRole.FAIRY_PLANNER),
                          "{bcrypt}encoded");
                      throw new IllegalStateException("simulated failure");
                    }))
        .isInstanceOf(IllegalStateException.class);
    assertThat(jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, id))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from local_credentials where user_id = ?", Integer.class, id))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from user_roles where user_id = ?", Integer.class, id))
        .isZero();
  }
}
