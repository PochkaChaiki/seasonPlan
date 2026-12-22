package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.api.ActorRole;
import java.nio.file.Path;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@Testcontainers
class ParticipantProvisioningTest {
  private static final String DIRECTORY = "/work-participants";
  private static final String ELIGIBLE = DIRECTORY + "/registration/eligible-accounts";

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
  }

  @AfterAll
  static void closeApplicationBeforeContainerStops(ConfigurableApplicationContext context) {
    new TestContextManager(ParticipantProvisioningTest.class)
        .getTestContext()
        .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
    assertThat(context.isActive()).isFalse();
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  @Test
  void coordinatorRegistersEligibleAccountAndCannotBindItTwice() throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = "registered-" + UUID.randomUUID();
    mvc.perform(registration(id, participant.userId()).with(user(coordinator)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.talents[0]").value("water"));
    mvc.perform(get(DIRECTORY + "/{id}", id).with(user(coordinator)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.availability[0].start").value("2026-01-01T10:00:00"));
    assertThat(
            jdbc.queryForObject(
                "select account_id from work_participant_accounts where participant_id = ?",
                UUID.class,
                id))
        .isEqualTo(participant.userId());
    assertThat(
            jdbc.queryForObject(
                "select actor_id from work_participant_provisions where participant_id = ?",
                String.class,
                id))
        .isEqualTo(coordinator.userId().toString());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where action ="
                    + " 'WORK_PARTICIPANT_PROVISIONED' and actor_id = ?",
                Integer.class,
                coordinator.userId().toString()))
        .isEqualTo(1);
    mvc.perform(registration(id + "-second", participant.userId()).with(user(coordinator)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PARTICIPANT_ACCOUNT_ALREADY_LINKED"));
    var secondAccount = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    mvc.perform(registration(id, secondAccount.userId()).with(user(coordinator)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PARTICIPANT_ID_UNAVAILABLE"));
    mvc.perform(get(DIRECTORY + "/{id}", id + "-second").with(user(coordinator)))
        .andExpect(status().isNotFound());
  }

  @Test
  void selectionOmitsDisabledIneligibleAndLinkedAccountsAndPostRechecksEligibility()
      throws Exception {
    var coordinator = account(true, false, ActorRole.TALENT_COORDINATOR);
    var eligible = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    var disabled = account(false, false, ActorRole.FAIRY_PARTICIPANT);
    var planner = account(true, false, ActorRole.FAIRY_PLANNER);
    var alreadyLinked = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    jdbc.update(
        "insert into work_participant_accounts(participant_id, account_id) values (?, ?)",
        "existing-" + UUID.randomUUID(),
        alreadyLinked.userId());
    var result =
        mvc.perform(get(ELIGIBLE + "?limit=100").with(user(coordinator)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.hasMore").value(false))
            .andExpect(jsonPath("$.items[*].username").isEmpty())
            .andExpect(jsonPath("$.items[*].roles").isEmpty())
            .andReturn();
    assertThat(result.getResponse().getContentAsString())
        .contains(eligible.userId().toString())
        .doesNotContain(
            disabled.userId().toString(),
            planner.userId().toString(),
            alreadyLinked.userId().toString());
    String id = "not-registered-" + UUID.randomUUID();
    for (UUID target : new UUID[] {disabled.userId(), planner.userId(), UUID.randomUUID(), null}) {
      mvc.perform(registration(id, target).with(user(coordinator)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors.accountId").isArray());
    }
    mvc.perform(get(DIRECTORY + "/{id}", id).with(user(coordinator)))
        .andExpect(status().isNotFound());
  }

  @Test
  void registrationAndSelectionDenyAdministratorWithoutCoordinatorRole() throws Exception {
    var administrator = account(true, true);
    var participant = account(true, false, ActorRole.FAIRY_PARTICIPANT);
    String id = "denied-" + UUID.randomUUID();
    mvc.perform(get(ELIGIBLE)).andExpect(status().isUnauthorized());
    mvc.perform(get(ELIGIBLE).with(user(administrator))).andExpect(status().isForbidden());
    mvc.perform(registration(id, participant.userId())).andExpect(status().isUnauthorized());
    mvc.perform(registration(id, participant.userId()).with(user(administrator)))
        .andExpect(status().isForbidden());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from work_participants where id = ?", Integer.class, id))
        .isZero();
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
