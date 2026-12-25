package com.seasonplan.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LocalUserAdministration;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.NaturalCalendarValidation;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.util.List;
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
@ActiveProfiles("dev")
@Testcontainers
class PostgresCalendarPreviewTest {
  private static final String ISSUANCE = "/reference/calendar-validations";
  private static final String PREVIEW = "/reference/calendar-preview";
  private static final String EDITOR_PAYLOAD =
      """
      {"seasonType":"SPRING","targetTerritories":["Северный лес","Центральная долина"],
       "timeWindows":[{"start":"2027-03-01T09:00:00","end":"2027-03-05T18:00:00"}],
       "schedule":{
         "seasonPeriod":{"start":"2027-03-01T00:00:00","end":"2027-06-01T00:00:00"},
         "launchWindow":{"start":"2027-03-01T09:00:00","end":"2027-03-05T18:00:00"},
         "completionWindow":{"start":"2027-05-30T09:00:00","end":"2027-05-31T18:00:00"}},
       "naturalPhenomenonParameters":{"blooming":"early"},
       "targetClimateMetrics":{"temperature":12,"humidity":60,"pollen_density":1}}
      """;
  private static final String REJECTED =
      EDITOR_PAYLOAD.replace(
          "\"blooming\":\"early\"", "\"blooming\":\"early\",\"calendarAllowed\":\"false\"");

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
  static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", () -> "seasonplan_app");
    registry.add("spring.datasource.password", () -> "runtime-test-only");
    registry.add("spring.liquibase.user", postgres::getUsername);
    registry.add("spring.liquibase.password", postgres::getPassword);
    registry.add("DEV_ADMIN_USERNAME", () -> "preview-test-admin");
    registry.add("DEV_ADMIN_PASSWORD", () -> "local-disposable-password");
  }

  @AfterAll
  static void closeApplicationBeforeContainerStops(ConfigurableApplicationContext context) {
    assertThat(postgres.isRunning()).isTrue();
    new TestContextManager(PostgresCalendarPreviewTest.class)
        .getTestContext()
        .markApplicationContextDirty(
            org.springframework.test.annotation.DirtiesContext.HierarchyMode.EXHAUSTIVE);
    assertThat(context.isActive()).isFalse();
  }

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired JdbcTemplate jdbc;
  @Autowired LocalUserAdministration users;
  @Autowired NaturalCalendarValidation planningCalendar;

  @Test
  void editorIssuanceFailsAtFreshnessEvenThoughDevPlanningUsesMock() throws Exception {
    var planner = signIn(ActorRole.FAIRY_PLANNER);
    var allowed = planningCalendar.assess(json.readValue(EDITOR_PAYLOAD, CalendarRequest.class));
    assertThat(allowed.findings()).isEmpty();
    assertThat(allowed.receipt()).isNull();
    assertThat(planningCalendar.validate(json.readValue(REJECTED, CalendarRequest.class)))
        .containsExactly("natural calendar rules reject this season plan");

    final var before = writes();
    mvc.perform(withCsrf(submit(ISSUANCE, EDITOR_PAYLOAD).cookie(planner.session())))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("REFERENCE_UNAVAILABLE"))
        .andExpect(jsonPath("$.capability").value("calendar-freshness"));
    assertThat(writes()).isEqualTo(before);
  }

  @Test
  void previewChecksEditorPayloadAndMockRejectionWithoutWriting() throws Exception {
    var planner = signIn(ActorRole.FAIRY_PLANNER);
    final var before = writes();
    mvc.perform(withCsrf(submit(PREVIEW, EDITOR_PAYLOAD).cookie(planner.session())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.source").value("MOCK"))
        .andExpect(jsonPath("$.findings").isEmpty())
        .andExpect(jsonPath("$.id").doesNotExist())
        .andExpect(jsonPath("$.evidence").doesNotExist());
    mvc.perform(withCsrf(submit(PREVIEW, REJECTED).cookie(planner.session())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.source").value("MOCK"))
        .andExpect(
            jsonPath("$.findings[0]").value("natural calendar rules reject this season plan"));
    mvc.perform(
            withCsrf(
                submit(PREVIEW, EDITOR_PAYLOAD.replace("2027-03-01T09:00:00", "bad"))
                    .cookie(planner.session())))
        .andExpect(status().isBadRequest());
    mvc.perform(withCsrf(submit(PREVIEW, "{}").cookie(planner.session())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.seasonType").isArray());
    assertThat(writes()).isEqualTo(before);
  }

  @Test
  void previewRequiresSessionCsrfAndEnabledPlannerAccount() throws Exception {
    var planner = signIn(ActorRole.FAIRY_PLANNER);
    var other = signIn(ActorRole.CHIEF_GUARDIAN);
    final var before = writes();
    mvc.perform(withCsrf(submit(PREVIEW, EDITOR_PAYLOAD)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    mvc.perform(submit(PREVIEW, EDITOR_PAYLOAD).cookie(planner.session()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    mvc.perform(withCsrf(submit(PREVIEW, EDITOR_PAYLOAD).cookie(other.session())))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    jdbc.update("update users set enabled = false where id = ?", planner.id());
    mvc.perform(withCsrf(submit(PREVIEW, EDITOR_PAYLOAD).cookie(planner.session())))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    assertThat(writes()).isEqualTo(before);
  }

  private SignedIn signIn(ActorRole role) throws Exception {
    var account =
        users.createUser(
            new CurrentActor(UUID.randomUUID(), "preview-test-admin", Set.of(), true),
            new LocalUserAdministration.CreateUserCommand(
                "preview-" + UUID.randomUUID(), "Calendar preview", "test-password", Set.of(role)));
    var response =
        mvc.perform(
                withCsrf(
                    post("/auth/login")
                        .param("username", account.username())
                        .param("password", "test-password")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
    var session = response.getCookie("SESSION");
    assertThat(session).isNotNull();
    return new SignedIn(account.id(), session);
  }

  private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request)
      throws Exception {
    var response =
        mvc.perform(get("/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
    var token = json.readTree(response.getContentAsByteArray());
    return request
        .cookie(response.getCookie("XSRF-TOKEN"))
        .header(token.get("headerName").asText(), token.get("token").asText());
  }

  private static MockHttpServletRequestBuilder submit(String route, String body) {
    return post(route).contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private List<Long> writes() {
    return List.of(
        jdbc.queryForObject("select count(*) from calendar_validation_evidence", Long.class),
        jdbc.queryForObject("select count(*) from season_plans", Long.class),
        jdbc.queryForObject("select count(*) from audit_log_entries", Long.class));
  }

  private record SignedIn(UUID id, Cookie session) {}
}
