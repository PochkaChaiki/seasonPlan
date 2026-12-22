package com.seasonplan.security.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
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
  }

  @Autowired LocalUserAdministration service;
  @Autowired UserAccountRepository accounts;
  @Autowired AccountTransaction transaction;
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mvc;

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
