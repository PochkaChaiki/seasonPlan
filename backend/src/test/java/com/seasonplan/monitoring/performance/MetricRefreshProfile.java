package com.seasonplan.monitoring.performance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.lifecycle.service.SeasonPlanTestFixture;
import com.seasonplan.monitoring.adapter.in.scheduling.MetricImportScheduler;
import com.seasonplan.monitoring.adapter.out.persistence.JdbcMetricHistoryQueries;
import com.seasonplan.monitoring.adapter.out.persistence.JdbcMetricImportJobs;
import com.seasonplan.monitoring.api.MetricHistoryQueries;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.api.MetricIngestion.Observation;
import com.seasonplan.monitoring.application.MetricImportService;
import com.seasonplan.monitoring.application.port.MetricSourceClient;
import com.seasonplan.monitoring.application.port.MetricSourcePolicy;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.application.SeasonPlanService;
import com.seasonplan.shared.application.QueryPage;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.support.ScheduledMethodRunnable;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestContextManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Local integration measurement for TC-21-4, not formal operations acceptance. */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MetricRefreshProfile {
  private static final String MEASUREMENT = "TC-21-4 local integration measurement";
  private static final String RUNTIME = "pr03_app";
  private static final String RUNTIME_PASSWORD = UUID.randomUUID().toString();
  private static final String TERRITORY = "north-grove";
  private static final long PUBLICATION_SECONDS = 30;

  @Container
  static final PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:14")
          .withUsername("pr03_owner")
          .withPassword(UUID.randomUUID().toString())
          .withCommand("postgres", "-c", "track_commit_timestamp=on");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    try (var connection = ownerDataSource().getConnection();
        var secret = connection.prepareStatement("select set_config('pr03.password', ?, false)");
        var provision = connection.createStatement()) {
      secret.setString(1, RUNTIME_PASSWORD);
      secret.execute();
      provision.execute("create role seasonplan_runtime nologin");
      provision.execute(
          """
          do $$ begin
            execute format('create role pr03_app login in role seasonplan_runtime password %L',
                           current_setting('pr03.password'));
          end $$
          """);
    }
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", () -> RUNTIME);
    registry.add("spring.datasource.password", () -> RUNTIME_PASSWORD);
    registry.add("spring.liquibase.user", postgres::getUsername);
    registry.add("spring.liquibase.password", postgres::getPassword);
    registry.add("seasonplan.incident-rules.version", () -> "pr03-v1");
    for (var type : MagicIncident.Type.values()) {
      registry.add("seasonplan.incident-rules.severity." + type.name(), () -> "HIGH");
    }
    registry.add("seasonplan.execution-rules.version", () -> "pr03-v1");
    registry.add("seasonplan.execution-rules.required-events", () -> "LAUNCH_VALIDATED");
    for (String metric : List.of("temperature", "humidity", "pollen_density")) {
      var prefix = "seasonplan.execution-rules.metrics." + metric;
      registry.add(prefix + ".tolerance", () -> "2");
      registry.add(prefix + ".owner", () -> "test-owner");
      registry.add(prefix + ".response-seconds", () -> "3600");
    }
  }

  private static DriverManagerDataSource ownerDataSource() {
    return new DriverManagerDataSource(
        postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
  }

  @AfterAll
  static void closeApplicationBeforeContainerStops() {
    new TestContextManager(MetricRefreshProfile.class)
        .getTestContext()
        .markApplicationContextDirty(DirtiesContext.HierarchyMode.EXHAUSTIVE);
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class ScheduledImport {
    @Bean
    Feed feed(JdbcTemplate jdbc) {
      return new Feed(jdbc);
    }

    @Bean
    MetricImportScheduler scheduler(
        Feed feed,
        MetricIngestion ingestion,
        CommandTransaction tx,
        AuditTrail audit,
        Clock clock) {
      var jobs = new JdbcMetricImportJobs(feed.jdbc);
      return new MetricImportScheduler(
          new MetricImportService(jobs, feed, ingestion, tx, audit, feed, clock));
    }
  }

  private record Fetch(Instant at, String cursor, String nextCursor, List<Observation> expected) {}

  private record Attempt(
      UUID token,
      Instant start,
      String cursor,
      Instant end,
      String phase,
      String nextCursor,
      String outcomeXid) {}

  // Only the source and its grant are test doubles. One isolated, append-only cursor stream.
  static final class Feed implements MetricSourceClient, MetricSourcePolicy {
    private final String source = "pr03-" + UUID.randomUUID();
    private final List<Observation> published = new ArrayList<>();
    private final Map<UUID, Fetch> fetches = new HashMap<>();
    private final JdbcTemplate jdbc;
    private UUID plan;
    private UUID job;
    private String expectedCursor = "";

    Feed(JdbcTemplate jdbc) {
      this.jdbc = jdbc;
    }

    synchronized void bind(UUID plan, UUID job) {
      this.plan = plan;
      this.job = job;
    }

    Instant now() {
      return jdbc.queryForObject("select clock_timestamp()", Timestamp.class).toInstant();
    }

    synchronized Instant publish(Instant cutoff) {
      var value = BigDecimal.valueOf(1700L + published.size(), 2);
      var actual = now();
      if (cutoff == null || !actual.isAfter(cutoff)) {
        var item =
            new Observation(
                TERRITORY,
                source,
                "event-" + published.size(),
                version(),
                "temperature",
                "CELSIUS",
                value,
                actual);
        published.add(item);
        System.out.println(MEASUREMENT + " publication " + item);
      }
      return actual;
    }

    @Override
    public String version() {
      return "pr03-v1";
    }

    @Override
    public synchronized CurrentActor authorize(UUID id, String name) {
      if (!id.equals(plan) || !name.equals(source)) {
        throw new IllegalArgumentException("unexpected stream");
      }
      return new CurrentActor(new UUID(0, 1), "pr03", Set.of(ActorRole.CLIMATE_BALANCER));
    }

    @Override
    public synchronized Page fetch(UUID id, String name, String cursor, int limit) {
      var token = new JdbcMetricImportJobs(jdbc).get(job).token();
      if (!cursor.equals(expectedCursor)) {
        throw new IllegalStateException("source cursor skipped or replayed a publication");
      }
      int offset = cursor.isEmpty() ? 0 : Integer.parseInt(cursor);
      var expected =
          List.copyOf(published.subList(offset, Math.min(offset + limit, published.size())));
      var nextCursor = Integer.toString(offset + expected.size());
      if (token == null
          || fetches.putIfAbsent(token, new Fetch(now(), cursor, nextCursor, expected)) != null) {
        throw new IllegalStateException("fetch does not identify a unique claim");
      }
      expectedCursor = nextCursor;
      return new Page("metrics-v1-proposed", name, version(), id, nextCursor, expected);
    }

    synchronized Fetch fetchFor(UUID token) {
      return fetches.get(token);
    }
  }

  @Test
  @Timeout(value = 35, unit = TimeUnit.MINUTES)
  @DisplayName("TC-21-4 local integration measurement: scheduled PostgreSQL COMMITs")
  void scheduledUpdates(
      @Autowired Feed feed,
      @Autowired SeasonPlanService plans,
      @Autowired ScheduledAnnotationBeanPostProcessor scheduler)
      throws Exception {
    var db = feed.jdbc;
    assumeTrue(
        scheduler.getScheduledTasks().stream()
            .anyMatch(
                task ->
                    task.getTask().getRunnable() instanceof ScheduledMethodRunnable method
                        && method.getTarget() instanceof MetricImportScheduler),
        "BLOCKED: metric scheduler is not registered");
    assumeTrue(
        "on".equals(db.queryForObject("show track_commit_timestamp", String.class)),
        "BLOCKED: independent COMMIT clock required");
    verifyRuntime(db);
    var owner = new JdbcTemplate(ownerDataSource());
    try (var sql = new ClassPathResource("db/pr03-cycle-evidence.sql").getInputStream()) {
      owner.execute(new String(sql.readAllBytes(), StandardCharsets.UTF_8));
    }
    var draft = SeasonPlanTestFixture.validPlanDraft("planner");
    var plan = plans.createDraft(draft, ActorRole.FAIRY_PLANNER, "planner").id();
    db.update("update season_plans set status='ACTIVE' where id=?", plan);
    var job = UUID.randomUUID();
    feed.bind(plan, job);
    var start = feed.publish(null);
    var firstLimit = start.plusSeconds(120);
    System.out.printf(
        "%s plan=%s start=%s firstLimit=%s clock=PostgreSQL/us%n",
        MEASUREMENT, plan, start, firstLimit);
    new JdbcMetricImportJobs(db).ensure(job, plan, feed.source, 60, 100, start);

    // New physical connections, not the importer's pool or a transaction's uncommitted view.
    var reader =
        new JdbcTemplate(
            new DriverManagerDataSource(postgres.getJdbcUrl(), RUNTIME, RUNTIME_PASSWORD));
    var verified = new HashMap<UUID, RefreshWindow.Cycle>();
    var next = start.plusSeconds(PUBLICATION_SECONDS);
    while (true) {
      var through = feed.now();
      var attempts = attempts(reader, job);
      assumeTrue(
          attempts.stream().noneMatch(attempt -> attempt.start() == null),
          "BLOCKED: missing claim COMMIT timestamp");
      var cycles = new HashMap<UUID, RefreshWindow.Cycle>();
      for (var attempt : attempts) {
        if (attempt.start().isAfter(through)) {
          continue;
        }
        var fetch = feed.fetchFor(attempt.token());
        cycles.put(
            attempt.token(),
            verified.getOrDefault(
                attempt.token(),
                new RefreshWindow.Cycle(
                    attempt.start(), fetch == null ? null : fetch.at(), null, null, false)));
      }
      // Resolve terminal attempts in time order; the fourth verified cycle can shorten the cutoff.
      var terminal =
          attempts.stream()
              .filter(attempt -> attempt.end() != null)
              .filter(
                  attempt ->
                      !attempt.end().isAfter(through) && !verified.containsKey(attempt.token()))
              .sorted(Comparator.comparing(Attempt::end))
              .toList();
      var result = RefreshWindow.reconcile(firstLimit, through, cycles.values());
      for (var attempt : terminal) {
        if (attempt.end().isAfter(result.deadline())) {
          break;
        }
        var cycle = verifyCycle(reader, plan, attempt, feed.fetchFor(attempt.token()));
        verified.put(attempt.token(), cycle);
        cycles.put(attempt.token(), cycle);
        result = RefreshWindow.reconcile(firstLimit, through, cycles.values());
      }
      if (!next.isAfter(result.deadline()) && !through.isBefore(next)) {
        var actual = feed.publish(result.deadline());
        if (!RefreshWindow.publicationOnTime(next, actual, result.deadline())) {
          assertThat(result.verdict()).as("%s %s", MEASUREMENT, result).isNotEqualTo("FAIL");
          assumeTrue(false, "BLOCKED: publication slot " + next + " recorded at " + actual);
        }
        next = next.plusSeconds(PUBLICATION_SECONDS);
      }
      if (!through.isBefore(result.deadline())) {
        System.out.println(MEASUREMENT + " " + result);
        assumeTrue(
            !result.verdict().equals("BLOCKED"), "BLOCKED: unmatched scheduled cycle: " + cycles);
        assertThat(result.verdict()).isEqualTo("PASS");
        return;
      }
      TimeUnit.SECONDS.sleep(1);
    }
  }

  private static void verifyRuntime(JdbcTemplate db) {
    var sql =
        """
        select session_user = ? and current_user = ? and not rolsuper and not rolcreaterole
          and not rolcreatedb and not rolreplication and not rolbypassrls
          and pg_has_role(current_user, 'seasonplan_runtime', 'member')
          and (select pg_get_userbyid(relowner)
                 from pg_class where oid = 'metric_import_jobs'::regclass) = ?
          and current_setting('server_version_num')::int / 10000 = 14
        from pg_roles where rolname = current_user
        """;
    assumeTrue(
        Boolean.TRUE.equals(
            db.queryForObject(sql, Boolean.class, RUNTIME, RUNTIME, postgres.getUsername())),
        "BLOCKED: expected PostgreSQL 14 with separate runtime and migration identities");
  }

  private static List<Attempt> attempts(JdbcTemplate reader, UUID job) {
    return reader.query(
        """
        select a.token, a.cursor_value, pg_xact_commit_timestamp(a.xmin) as started,
          pg_xact_commit_timestamp(o.xmin) as finished, o.phase, o.cursor_value as next_cursor,
          o.xmin::text as outcome_xid
        from pr03_cycle_evidence a left join pr03_cycle_evidence o
          on o.job_id = a.job_id and o.token = a.token and o.phase <> 'claim'
        where a.job_id = ? and a.phase = 'claim'
        """,
        (rs, row) ->
            new Attempt(
                rs.getObject("token", UUID.class),
                instant(rs.getTimestamp("started")),
                rs.getString("cursor_value"),
                instant(rs.getTimestamp("finished")),
                rs.getString("phase"),
                rs.getString("next_cursor"),
                rs.getString("outcome_xid")),
        job);
  }

  private static Instant instant(Timestamp time) {
    return time == null ? null : time.toInstant();
  }

  private static RefreshWindow.Cycle verifyCycle(
      JdbcTemplate reader, UUID plan, Attempt attempt, Fetch fetch) {
    var fetched = fetch == null ? null : fetch.at();
    Instant commit = null;
    boolean failed = "fail".equals(attempt.phase());
    if (!failed && fetch != null) {
      failed =
          fetched.isBefore(attempt.start())
              || fetched.isAfter(attempt.end())
              || !attempt.cursor().equals(fetch.cursor())
              || !attempt.nextCursor().equals(fetch.nextCursor())
              || fetch.expected().isEmpty();
      if (!failed) {
        var history = checkHistory(reader, plan, attempt, fetch);
        failed = history.mismatch();
        commit = history.commit();
      }
    }
    System.out.printf(
        "%s claim=%s start=%s fetch=%s end=%s xid=%s phase=%s commit=%s failed=%s%n",
        MEASUREMENT,
        attempt.token(),
        attempt.start(),
        fetched,
        attempt.end(),
        attempt.outcomeXid(),
        attempt.phase(),
        commit,
        failed);
    return new RefreshWindow.Cycle(attempt.start(), fetched, attempt.end(), commit, failed);
  }

  private record History(Instant commit, boolean mismatch) {}

  private static History checkHistory(
      JdbcTemplate reader, UUID plan, Attempt attempt, Fetch fetch) {
    var filter =
        new MetricHistoryQueries.Filter(MetricDefinition.TEMPERATURE, TERRITORY, null, null);
    var history =
        new JdbcMetricHistoryQueries(reader)
            .history(plan, filter, new QueryPage.Request(100, 0))
            .items();
    var committed =
        reader.queryForList(
            "select id from climate_metrics where season_plan_id=? and xmin::text=?",
            UUID.class,
            plan,
            attempt.outcomeXid());
    if (committed.size() != fetch.expected().size()) {
      return new History(null, true);
    }
    var times = new ArrayList<Instant>();
    for (var observation : fetch.expected()) {
      var rows =
          history.stream()
              .filter(
                  row ->
                      row.metric().source().equals(observation.source())
                          && row.metric().sourceEventId().equals(observation.eventId()))
              .toList();
      if (rows.size() != 1) {
        return new History(null, true);
      }
      var row = rows.get(0);
      if (!committed.contains(row.metric().id())
          || row.evidence() == null
          || !Objects.equals(row.evidence().observation(), observation)
          || !row.metric().seasonPlanId().equals(plan)) {
        return new History(null, true);
      }
      var time =
          instant(
              reader.queryForObject(
                  "select pg_xact_commit_timestamp(xmin) from climate_metrics "
                      + "where id=? and canonical",
                  Timestamp.class,
                  row.metric().id()));
      if (time == null) {
        return new History(null, false);
      }
      if (!time.equals(attempt.end()) || time.isBefore(observation.observedAt())) {
        return new History(null, true);
      }
      times.add(time);
      System.out.printf(
          "%s claim=%s key=%s xid=%s commit=%s%n",
          MEASUREMENT, attempt.token(), observation.eventId(), attempt.outcomeXid(), time);
    }
    return new History(RefreshWindow.lastCommit(times), false);
  }
}
