package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.api.ActorRole;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@Testcontainers
class ParticipantProfileTest {
  private static final String DIRECTORY = "/work-participants";
  private static final String SELF = "/me/work-participant";
  private static final String PROFILE = DIRECTORY + "/{id}/profile";
  private static final String AUDIT = "WORK_PARTICIPANT_PROFILE_UPDATED";

  @Container
  static final PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:14")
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
    registry.add("seasonplan.execution-rules.version", () -> "profile-test-v1");
    registry.add("seasonplan.execution-rules.required-events", () -> "LAUNCH_VALIDATED");
    for (String metric : List.of("temperature", "humidity", "pollen_density")) {
      var prefix = "seasonplan.execution-rules.metrics." + metric + ".";
      registry.add(prefix + "tolerance", () -> "2");
      registry.add(prefix + "owner", () -> "test-owner");
      registry.add(prefix + "response-seconds", () -> "3600");
    }
  }

  @AfterAll
  static void closeApplicationBeforeContainerStops(ConfigurableApplicationContext context) {
    new TestContextManager(ParticipantProfileTest.class)
        .getTestContext()
        .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
    assertThat(context.isActive()).isFalse();
  }

  @Autowired MockMvc mvc;
  @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;
  @Autowired com.seasonplan.reference.adapter.out.configuration.ConfiguredExecutionRules rules;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  @Test
  void coordinatorAndMultiRoleOwnerShareVersionAndPreserveRegistration() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PLANNER, ActorRole.FAIRY_PARTICIPANT);
    String id = register(coordinator, participant);
    var evidence =
        jdbc.queryForMap("select * from work_participant_provisions where participant_id = ?", id);
    String initial =
        mvc.perform(get(PROFILE, id).with(user(coordinator)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    assertThat(initial).isNotBlank();
    assertThat(
            mvc.perform(get(SELF).with(user(participant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.accountId").doesNotExist())
                .andReturn()
                .getResponse()
                .getHeader("ETag"))
        .isEqualTo(initial);
    String edited =
        mvc.perform(profile(id, initial, profileBody()).with(user(coordinator)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Edited"))
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    assertThat(edited).isNotBlank().isNotEqualTo(initial);
    mvc.perform(talents(initial, "{\"talents\":[\"water\"]}").with(user(participant)))
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("PARTICIPANT_EDIT_TOKEN_STALE"));
    String replacementTalents = "{\"talents\":[\"moss\",\"custom:Moonlight\"]}";
    mvc.perform(talents(edited, replacementTalents).with(user(participant)))
        .andExpect(status().isOk());
    mvc.perform(get(PROFILE, id).with(user(coordinator)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.displayName").value("Edited"))
        .andExpect(jsonPath("$.talents.length()").value(2))
        .andExpect(jsonPath("$.availability[0].start").value("2026-01-02T10:00:00"));
    assertThat(
            jdbc.queryForMap(
                "select * from work_participant_provisions where participant_id = ?", id))
        .isEqualTo(evidence);
    assertThat(
            jdbc.queryForObject(
                "select account_id from work_participant_accounts where participant_id = ?",
                UUID.class,
                id))
        .isEqualTo(participant.userId());
    assertThat(
            jdbc.queryForList(
                "select actor_id from audit_log_entries where action = ? and object_id = ?",
                String.class,
                AUDIT,
                id))
        .containsExactlyInAnyOrder(
            coordinator.userId().toString(), participant.userId().toString());
  }

  @Test
  void rejectsUnscopedAccessAndInvalidRequests() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    var unlinked = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    var admin = account(true, true);
    String id = register(coordinator, participant);
    mvc.perform(get(SELF)).andExpect(status().isUnauthorized());
    mvc.perform(get(SELF).with(user(coordinator))).andExpect(status().isForbidden());
    mvc.perform(get(SELF).with(user(unlinked))).andExpect(status().isNotFound());
    mvc.perform(get(PROFILE, id).with(user(participant))).andExpect(status().isForbidden());
    mvc.perform(get(PROFILE, id).with(user(admin))).andExpect(status().isForbidden());
    String etag =
        mvc.perform(get(SELF).with(user(participant)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    mvc.perform(
            put(SELF + "/talents")
                .with(user(participant))
                .header("If-Match", etag)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"talents\":[\"water\"]}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    mvc.perform(talents(null, "{\"talents\":[\"water\"]}").with(user(participant)))
        .andExpect(status().isPreconditionRequired());
    mvc.perform(talents("*", "{\"talents\":[\"water\"]}").with(user(participant)))
        .andExpect(status().isBadRequest());
    for (String invalid :
        new String[] {
          "{\"talents\":[]}",
          "{\"talents\":[\" \"]}",
          "{\"talents\":[null]}",
          "{\"talents\":[1]}",
          "{\"talents\":[\"water\"],\"id\":\"other\"}",
          "{\"talents\":[\"water\"],\"displayName\":\"other\"}"
        }) {
      mvc.perform(talents(etag, invalid).with(user(participant)))
          .andExpect(status().isBadRequest());
    }
    mvc.perform(
            profile(id, etag, profileBody().replace("2026-01-02T11:00:00", "2026-01-02T09:00:00"))
                .with(user(coordinator)))
        .andExpect(status().isBadRequest());
    mvc.perform(
            profile(
                    id,
                    etag,
                    profileBody().replace("\"displayName\"", "\"accountId\":null,\"displayName\""))
                .with(user(coordinator)))
        .andExpect(status().isBadRequest());
    jdbc.update("update users set enabled = false where id = ?", participant.userId());
    mvc.perform(get(SELF).with(user(participant))).andExpect(status().isForbidden());
    mvc.perform(talents(etag, "{\"talents\":[\"water\"]}").with(user(participant)))
        .andExpect(status().isForbidden());
  }

  @Test
  void profileDirectoryPagesOnlyLinkedProfilesWithoutChangingAssignmentDirectory()
      throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = register(coordinator, participant);
    String legacy = "0-legacy-" + UUID.randomUUID();
    jdbc.update("insert into work_participants (id, display_name) values (?, 'Legacy')", legacy);
    String route = DIRECTORY + "/profiles/page";
    mvc.perform(get(route).with(user(coordinator)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id == '%s')]", legacy).isEmpty())
        .andExpect(jsonPath("$[?(@.id == '%s')].displayName", id).value("Participant"))
        .andExpect(jsonPath("$[?(@.id == '%s')].talents[0]", id).value("water"))
        .andExpect(jsonPath("$[*].accountId").isEmpty())
        .andExpect(jsonPath("$[*].profileVersion").isEmpty());
    mvc.perform(get(route).param("limit", "1").with(user(coordinator)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1));
    mvc.perform(get(route).param("limit", "101").with(user(coordinator)))
        .andExpect(status().isBadRequest());
    mvc.perform(get(route).with(user(participant))).andExpect(status().isForbidden());
    mvc.perform(get(DIRECTORY).with(user(participant)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id == '%s')].displayName", legacy).value("Legacy"));
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"CANCELLED", "COMPLETED"})
  void supersededProposalReturnsConflictOnlyToOwnerAfterTaskTerminates(String terminal)
      throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var owner = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    var replacement = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String ownerId = register(coordinator, owner);
    String replacementId = register(coordinator, replacement);
    UUID task = task();
    jdbc.update(
        "update season_plans set status = 'ACTIVE', execution_rules = cast(? as jsonb)"
            + " where id = (select season_plan_id from magic_tasks where id = ?)",
        mapper.writeValueAsString(rules.snapshot()),
        task);
    UUID old = assign(task, ownerId, "PROPOSED");
    jdbc.update("update fairy_assignments set status = 'SUPERSEDED' where id = ?", old);
    assign(task, replacementId, "PROPOSED");
    jdbc.update("update magic_tasks set status = ? where id = ?", terminal, task);
    String route = "/tasks/{task}/assignments/{assignment}/confirm";
    mvc.perform(post(route, task, old).with(csrf()).with(user(replacement)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.message").value("linked participant account required"));
    mvc.perform(post(route, task, old).with(csrf()).with(user(owner)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ASSIGNMENT_SUPERSEDED"));
    assertThat(auditCount(old.toString())).isZero();
  }

  @Test
  void anotherOwnersVersionCannotEditThisProfile() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var owner = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    var other = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    register(coordinator, owner);
    String otherId = register(coordinator, other);
    String etag =
        mvc.perform(get(SELF).with(user(owner)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    mvc.perform(talents(etag, "{\"talents\":[\"moss\"]}").with(user(other)))
        .andExpect(status().isPreconditionFailed());
    mvc.perform(get(SELF).with(user(other)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(otherId))
        .andExpect(jsonPath("$.talents[0]").value("water"));
  }

  @Test
  void profileVersionFactsAndAuditRollBackWithTheCommand() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = register(coordinator, participant);
    String etag =
        mvc.perform(get(SELF).with(user(participant)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              try {
                mvc.perform(profile(id, etag, profileBody()).with(user(coordinator)))
                    .andExpect(status().isOk());
              } catch (Exception failure) {
                throw new AssertionError(failure);
              }
              assertThat(auditCount(id)).isEqualTo(1);
              status.setRollbackOnly();
            });
    assertThat(auditCount(id)).isZero();
    assertThat(
            mvc.perform(get(SELF).with(user(participant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Participant"))
                .andExpect(jsonPath("$.talents.length()").value(1))
                .andExpect(jsonPath("$.availability[0].start").value("2026-01-01T10:00:00"))
                .andReturn()
                .getResponse()
                .getHeader("ETag"))
        .isEqualTo(etag);
  }

  private int auditCount(String id) {
    return jdbc.queryForObject(
        "select count(*) from audit_log_entries where action = ? and object_id = ?",
        Integer.class,
        AUDIT,
        id);
  }

  @Test
  void assignmentCommittedWhileEditWaitsPreventsTalentAndAvailabilityRemoval() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = register(coordinator, participant);
    String etag =
        mvc.perform(get(SELF).with(user(participant)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    UUID task = task();
    var executor = Executors.newSingleThreadExecutor();
    try {
      Future<ResultActions> edit =
          new TransactionTemplate(transactionManager)
              .execute(
                  status -> {
                    assign(task, id, "PROPOSED");
                    var response =
                        executor.submit(
                            () ->
                                mvc.perform(
                                    talents(etag, "{\"talents\":[\"moss\"]}")
                                        .with(user(participant))));
                    org.awaitility.Awaitility.await()
                        .pollInSameThread()
                        .atMost(Duration.ofSeconds(10))
                        .until(this::editWaitsForAssignment);
                    return response;
                  });
      edit.get(10, TimeUnit.SECONDS)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("PARTICIPANT_ASSIGNMENT_CONFLICT"));
    } finally {
      executor.shutdownNow();
    }
    mvc.perform(profile(id, etag, profileBody()).with(user(coordinator)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PARTICIPANT_ASSIGNMENT_CONFLICT"));
    assertThat(
            mvc.perform(get(SELF).with(user(participant)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.talents[0]").value("water"))
                .andReturn()
                .getResponse()
                .getHeader("ETag"))
        .isEqualTo(etag);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where action = ? and object_id = ?",
                Integer.class,
                AUDIT,
                id))
        .isZero();
  }

  private boolean editWaitsForAssignment() {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            select exists (select 1 from pg_locks waiter join pg_locks holder
              using (locktype, database, classid, objid, objsubid)
              where waiter.locktype = 'advisory' and not waiter.granted and holder.granted
                and holder.pid = pg_backend_pid())
            """,
            Boolean.class));
  }

  @Test
  void supersededAssignmentsDoNotBlockAnEditAndAreNotChanged() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = register(coordinator, participant);
    UUID old = assign(task(), id, "SUPERSEDED");
    var prior = jdbc.queryForMap("select * from fairy_assignments where id = ?", old);
    String etag =
        mvc.perform(get(SELF).with(user(participant)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getHeader("ETag");
    mvc.perform(talents(etag, "{\"talents\":[\"moss\"]}").with(user(participant)))
        .andExpect(status().isOk());
    assertThat(jdbc.queryForMap("select * from fairy_assignments where id = ?", old))
        .isEqualTo(prior);
  }

  private UUID task() {
    UUID plan = UUID.randomUUID();
    jdbc.update(
        """
        insert into season_plans (id, season_type, status, natural_phenomenon_parameters,
          target_climate_metrics, created_by, updated_by)
        values (?, 'SPRING', 'DRAFT', '{}', '{}', 'test', 'test')
        """,
        plan);
    UUID task = UUID.randomUUID();
    jdbc.update(
        """
        insert into magic_tasks (id, season_plan_id, title, required_talent, starts_at, ends_at,
          status, category, created_by, updated_by)
        values (?, ?, 'Task', 'water', '2026-01-01 10:00', '2026-01-01 11:00',
          'TODO', 'WATER', 'test', 'test')
        """,
        task,
        plan);
    return task;
  }

  private UUID assign(UUID task, String id, String status) {
    UUID assignment = UUID.randomUUID();
    jdbc.update(
        """
        insert into fairy_assignments (id, magic_task_id, fairy_id, role, talent, status,
          created_by, updated_by)
        values (?, ?, ?, 'role', 'water', ?, 'test', 'test')
        """,
        assignment,
        task,
        id,
        status);
    return assignment;
  }

  @Test
  void migrationAddsOnlyProfileMutationPrivilegesAndPreservesAuditActions() {
    assertThat(
            jdbc.queryForObject(
                """
                select not has_column_privilege(current_user, 'work_participants', 'profile_version', 'UPDATE')
                  and not has_column_privilege(current_user, 'work_participants', 'display_name', 'UPDATE')
                  and not has_column_privilege(current_user, 'work_participants', 'id', 'UPDATE')
                  and not has_table_privilege(current_user, 'work_participants', 'UPDATE,DELETE,TRUNCATE')
                  and not has_table_privilege(current_user, 'work_participant_talents', 'DELETE')
                  and not has_table_privilege(current_user, 'work_participant_availability', 'DELETE')
                  and not has_table_privilege(
                    current_user, 'work_participant_accounts', 'UPDATE,DELETE,TRUNCATE')
                  and not has_table_privilege(
                    current_user, 'work_participant_provisions', 'UPDATE,DELETE,TRUNCATE')
                  and not has_table_privilege(current_user, 'audit_log_entries', 'UPDATE,DELETE,TRUNCATE')
                """,
                Boolean.class))
        .isTrue();
    String constraint =
        jdbc.queryForObject(
            """
            select pg_get_constraintdef(oid) from pg_constraint
            where conrelid = 'audit_log_entries'::regclass
              and conname = 'audit_log_entries_action_check'
            """,
            String.class);
    assertThat(
            java.util.Arrays.stream(com.seasonplan.audit.api.AuditAction.values()).map(Enum::name))
        .allMatch(action -> constraint.contains("'" + action + "'"));
    assertThat(constraint).contains("'" + AUDIT + "'");
  }

  @Test
  void runtimeCanReplaceOnlyLinkedFactsAtTheMatchingVersion() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    var other = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = register(coordinator, participant);
    final String otherId = register(coordinator, other);
    String unlinked = "unlinked-" + UUID.randomUUID();
    jdbc.update(
        "insert into work_participants (id, display_name) values (?, 'Unlinked')", unlinked);
    assertThat(jdbc.queryForObject("select current_user", String.class))
        .isEqualTo("seasonplan_app");
    final UUID owner = participant.userId();
    UUID version = profileVersion(id);
    assertThat(directTalentReplacement(unlinked, profileVersion(unlinked), owner)).isFalse();
    assertThat(directTalentReplacement(otherId, profileVersion(otherId), owner)).isFalse();
    assertThat(directTalentReplacement(id, UUID.randomUUID(), owner)).isFalse();
    assertThatThrownBy(() -> directProfileReplacement(id, version, owner, "2026-01-02 11:00"))
        .rootCause()
        .isInstanceOfSatisfying(
            java.sql.SQLException.class,
            error -> assertThat(error.getSQLState()).isEqualTo("42501"));
    assertThatThrownBy(
            () -> directProfileReplacement(id, version, coordinator.userId(), "2026-01-02 09:00"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(profileVersion(id)).isEqualTo(version);
    assertThat(talentsFor(id)).containsExactly("water");
    UUID assignedTask = task();
    assign(assignedTask, id, "PROPOSED");
    assertThatThrownBy(() -> directTalentReplacement(id, version, owner))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(
            () -> directProfileReplacement(id, version, coordinator.userId(), "2026-01-02 11:00"))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(profileVersion(id)).isEqualTo(version);
    assertThat(auditCount(id)).isZero();
    jdbc.update("update magic_tasks set status = 'CANCELLED' where id = ?", assignedTask);
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              assertThat(directTalentReplacement(id, version, owner)).isTrue();
              assertThat(auditCount(id)).isOne();
              status.setRollbackOnly();
            });
    assertThat(profileVersion(id)).isEqualTo(version);
    assertThat(talentsFor(id)).containsExactly("water");
    assertThat(auditCount(id)).isZero();
    assertThat(directTalentReplacement(id, version, owner)).isTrue();
    assertThat(auditCount(id)).isOne();
    assertThat(
            jdbc.queryForMap(
                """
                select actor_id, comment from audit_log_entries
                where action = ? and object_id = ? and season_plan_id is null
                """,
                AUDIT,
                id))
        .containsEntry("actor_id", owner.toString())
        .containsEntry("comment", "Own participant talents updated");
    assertThat(directTalentReplacement(id, version, owner)).isFalse();
    assertThat(profileVersion(id)).isNotEqualTo(version);
    assertThat(talentsFor(id)).containsExactly("moss");
    assertThat(talentsFor(otherId)).containsExactly("water");
    assertThat(talentsFor(unlinked)).isEmpty();
    assertThat(
            jdbc.queryForObject(
                """
                select not exists (
                  select 1 from pg_proc p,
                    lateral aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) acl
                  where p.proname = 'replace_linked_work_participant_profile'
                    and p.pronamespace = 'public'::regnamespace
                    and acl.grantee = 0 and acl.privilege_type = 'EXECUTE')
                """,
                Boolean.class))
        .isTrue();
  }

  @Test
  void runtimeRejectsSnapshotOlderThanCommittedAssignment() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var owner = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = register(coordinator, owner);
    UUID task = task();
    final var assignment = new TransactionTemplate(transactionManager);
    assignment.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    var edit = new TransactionTemplate(transactionManager);
    edit.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    assertThatThrownBy(
            () ->
                edit.executeWithoutResult(
                    status -> {
                      UUID version = profileVersion(id);
                      assignment.executeWithoutResult(inserting -> assign(task, id, "PROPOSED"));
                      directTalentReplacement(id, version, owner.userId());
                    }))
        .rootCause()
        .isInstanceOfSatisfying(
            java.sql.SQLException.class,
            error -> assertThat(error.getSQLState()).isEqualTo("25000"));
    assertThat(talentsFor(id)).containsExactly("water");
    assertThat(auditCount(id)).isZero();
  }

  private UUID profileVersion(String id) {
    return jdbc.queryForObject(
        "select profile_version from work_participants where id = ?", UUID.class, id);
  }

  private List<String> talentsFor(String id) {
    return jdbc.queryForList(
        "select talent from work_participant_talents where participant_id = ?", String.class, id);
  }

  private boolean directTalentReplacement(String id, UUID expected, UUID actorId) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            select public.replace_linked_work_participant_profile(
              ?, ?, ?, null, array['moss'], null, null)
            """,
            Boolean.class,
            id,
            expected,
            actorId));
  }

  private boolean directProfileReplacement(String id, UUID expected, UUID actorId, String end) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            select public.replace_linked_work_participant_profile(
              ?, ?, ?, 'Edited', array['water'],
              array[timestamp '2026-01-02 10:00'], array[?::timestamp])
            """,
            Boolean.class,
            id,
            expected,
            actorId,
            end));
  }

  private String register(LocalUserDetails coordinator, LocalUserDetails participant)
      throws Exception {
    String id = "registered-" + UUID.randomUUID();
    mvc.perform(registration(id, participant.userId()).with(user(coordinator)))
        .andExpect(status().isOk());
    return id;
  }

  private static String profileBody() {
    return "{\"displayName\":\"Edited\",\"talents\":[\"water\",\"custom:Moonlight\"],"
        + "\"availability\":[{\"start\":\"2026-01-02T10:00:00\",\"end\":\"2026-01-02T11:00:00\"}]}";
  }

  private static MockHttpServletRequestBuilder profile(String id, String token, String body) {
    return put(PROFILE, id)
        .with(csrf())
        .header("If-Match", token)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static MockHttpServletRequestBuilder talents(String token, String body) {
    var request =
        put(SELF + "/talents").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body);
    return token == null ? request : request.header("If-Match", token);
  }

  private LocalUserDetails account(boolean enabled, boolean admin, ActorRole... roles) {
    UUID id = UUID.randomUUID();
    String username = "u" + id.toString().replace("-", "");
    jdbc.update(
        "insert into users(id, username, display_name, enabled, system_admin)"
            + " values (?, ?, ?, ?, ?)",
        id,
        username,
        "Test account",
        enabled,
        admin);
    for (ActorRole role : roles) {
      jdbc.update("insert into user_roles(user_id, role) values (?, ?)", id, role.name());
    }
    return new LocalUserDetails(
        id, username, "Test account", "unused", enabled, admin, Set.of(roles));
  }

  private MockHttpServletRequestBuilder registration(String id, UUID target) {
    return post(DIRECTORY)
        .with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"participant":{"id":"%s","displayName":"Participant","talents":["water"],
             "availability":[{"start":"2026-01-01T10:00:00","end":"2026-01-01T11:00:00"}]},
             "accountId":%s}
            """
                .formatted(id, target == null ? "null" : "\"" + target + "\""));
  }
}
