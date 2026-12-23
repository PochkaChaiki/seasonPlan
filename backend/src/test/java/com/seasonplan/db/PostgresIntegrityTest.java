package com.seasonplan.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** TestPlan_solo §5.2.1: SQL controls independent of application repositories and services. */
@Testcontainers
class PostgresIntegrityTest {
  @Container
  static final PostgreSQLContainer<?> postgres =
      new PostgreSQLContainer<>("postgres:14")
          .withDatabaseName("integrity")
          .withUsername("owner_test");

  private static final String APP = "integrity_app";
  private static final String PROBE = "trigger_probe";
  private static final UUID PLAN = new UUID(0, 1);
  private static final List<String> TABLES =
      List.of(
          "season_plans",
          "season_plan_target_territories",
          "season_plan_time_windows",
          "season_plan_material_revisions",
          "magic_tasks",
          "fairy_assignments",
          "pollen_reservations",
          "pollen_operations",
          "pollen_reservation_bindings",
          "ritual_sessions",
          "ritual_session_participants",
          "ritual_session_events",
          "climate_metrics",
          "magic_incidents",
          "correction_actions",
          "season_reports",
          "season_report_versions",
          "audit_log_entries");
  private static JdbcTemplate owner;
  private static JdbcTemplate runtime;

  @BeforeAll
  static void seedCommittedData() throws Exception {
    owner =
        new JdbcTemplate(
            new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    migrate();
    owner.execute(
        "create role integrity_app login password 'test-only' in role seasonplan_runtime");
    owner.execute("create role trigger_probe login password 'test-only'");
    owner.execute(
        "grant select, update, delete, truncate on ritual_sessions, climate_metrics, "
            + "audit_log_entries, season_report_versions to trigger_probe");
    runtime = new JdbcTemplate(login(APP));
    try (var connection = login(APP).getConnection();
        var statement = connection.createStatement()) {
      connection.setAutoCommit(false);
      assertThat(currentUser(connection)).isEqualTo(APP);
      statement.execute(
          new ClassPathResource("db/integrity-fixture.sql")
              .getContentAsString(StandardCharsets.UTF_8));
      connection.commit();
    }
  }

  private static DriverManagerDataSource login(String role) {
    return new DriverManagerDataSource(postgres.getJdbcUrl(), role, "test-only");
  }

  private static void migrate() throws Exception {
    var migration = new SpringLiquibase();
    migration.setDataSource(owner.getDataSource());
    migration.setResourceLoader(new DefaultResourceLoader());
    migration.setChangeLog("classpath:/db/changelog/db.changelog-master.yaml");
    migration.afterPropertiesSet();
  }

  private static String currentUser(Connection connection) throws SQLException {
    try (var query = connection.createStatement();
        var rows = query.executeQuery("select current_user")) {
      assertThat(rows.next()).isTrue();
      return rows.getString(1);
    }
  }

  private static Map<String, List<String>> snapshot(JdbcTemplate db) {
    return db.execute(
        (org.springframework.jdbc.core.ConnectionCallback<Map<String, List<String>>>)
            connection -> {
              var records = new LinkedHashMap<String, List<String>>();
              try (var query = connection.createStatement()) {
                for (String table : TABLES) {
                  var rows = new ArrayList<String>();
                  try (var result =
                      query.executeQuery(
                          "select to_jsonb(t)::text from " + table + " t order by 1")) {
                    while (result.next()) {
                      rows.add(result.getString(1));
                    }
                  }
                  assertThat(rows)
                      .as(table)
                      .hasSize(table.equals("season_report_versions") ? 2 : 1);
                  records.put(table, rows);
                }
              }
              return records;
            });
  }

  @Test
  void committedRowsRetainExactFieldsAndParentKeysOnNewConnections() {
    assertThat(runtime.queryForObject("select current_user", String.class)).isEqualTo(APP);
    var reading =
        runtime.queryForMap(
            "select * from climate_metrics where source=? and source_event_id=?",
            "db-test",
            "event-1");
    assertThat(reading)
        .containsEntry("season_plan_id", PLAN)
        .containsEntry("unit", "CELSIUS")
        .containsEntry("metric_key", "temperature")
        .containsEntry("canonical", true)
        .containsEntry("metric_value", new BigDecimal("23.0000000001"))
        .containsEntry(
            "measured_at", java.sql.Timestamp.from(Instant.parse("2030-03-01T09:00:00.123456Z")));
    var report =
        runtime.queryForMap(
            "select *, content::text as body from season_reports where id=?", new UUID(0, 3));
    assertThat(report)
        .containsEntry("season_plan_id", PLAN)
        .containsEntry("report_type", "JSON")
        .containsEntry("status", "GENERATED")
        .containsEntry("generated_by", "db-test")
        .containsEntry("body", "{\"temperature\": 23}")
        .containsEntry("exported_at", null)
        .containsEntry(
            "generated_at", java.sql.Timestamp.from(Instant.parse("2030-03-01T11:00:00Z")));
    String linkedPlan =
        """
        select p.id from season_plans p
        join season_plan_target_territories t on t.season_plan_id=p.id
        join season_plan_time_windows w on w.season_plan_id=p.id
        join magic_tasks m on m.season_plan_id=p.id
        join fairy_assignments a on a.magic_task_id=m.id
        join magic_incidents i on i.season_plan_id=p.id
        join correction_actions c on c.magic_incident_id=i.id and c.season_plan_id=p.id
        join season_plan_material_revisions h on h.season_plan_id=p.id
        join pollen_reservation_bindings b on b.season_plan_id=h.season_plan_id
          and b.material_revision=h.material_revision
        join pollen_operations o on o.id=b.request_operation_id
        where t.territory='north-grove' and w.starts_at='2030-03-01 09:00Z'
          and w.ends_at='2030-03-01 12:00Z' and m.category='WEATHER' and a.fairy_id='fairy-1'
          and h.snapshot #>> '{stamp,reason}'='CREATE' and b.reservation_id=?
          and o.receipt->>'id'=b.reservation_id::text and c.deduplication_key='cool-1'
        """;
    assertThat(runtime.queryForObject(linkedPlan, UUID.class, new UUID(0, 2))).isEqualTo(PLAN);
    String ritual =
        """
        select r.season_plan_id from ritual_sessions r
        join ritual_session_participants p on p.session_id=r.id
        join ritual_session_events e on e.session_id=r.id
        where r.result='SUCCESS' and r.completed_at='2030-03-01 09:02Z'
          and p.fairy_id='fairy-1' and e.event_type='LAUNCH_VALIDATED'
        """;
    assertThat(runtime.queryForObject(ritual, UUID.class)).isEqualTo(PLAN);
    assertArchive(runtime);
  }

  private static void assertArchive(JdbcTemplate db) {
    String archive =
        """
        select p.id from season_plans p
        join season_report_versions a on a.season_plan_id=p.id and a.status='APPROVED'
        join season_report_versions d on d.id=a.id and d.status='DRAFT' and d.season_plan_id=p.id
        join audit_log_entries l on l.season_plan_id=p.id
        where p.status='ARCHIVED' and a.id=? and a.title='Spring results' and a.version=1
          and a.payload->>'approvedBy'='chief' and a.payload->>'status'='APPROVED'
          and a.payload->'snapshot'=d.payload->'snapshot'
          and a.payload #>> '{snapshot,targets,temperature}'='20'
          and l.action='SEASON_PLAN_ARCHIVED' and l.actor_id='chief'
          and l.created_at='2030-03-01 12:00Z' and l.payload_hash is not null
        """;
    assertThat(db.queryForObject(archive, UUID.class, new UUID(0, 4))).isEqualTo(PLAN);
  }

  @ParameterizedTest(name = "§5.2.1: {1} rejects invalid data with {0}")
  @CsvSource({
    "23503,magic_tasks_season_plan_id_fkey",
    "23514,season_plan_time_windows_bounds_check",
    "23505,climate_metrics_import_key_unique",
    "23P01,season_plan_time_windows_no_overlap"
  })
  void singleConstraintViolationLeavesTheOriginalRowsIntact(String state, String constraint)
      throws SQLException {
    String sql =
        switch (state) {
          case "23503" ->
              "insert into magic_tasks(id,season_plan_id,title,required_talent,category,starts_at,"
                  + "ends_at,status,created_by,updated_by) "
                  + "select gen_random_uuid(),gen_random_uuid(),"
                  + "title,required_talent,category,starts_at,ends_at,status,created_by,updated_by "
                  + "from magic_tasks";
          case "23514" -> "update season_plan_time_windows set ends_at='2030-03-01 08:59Z'";
          case "23505" ->
              "insert into climate_metrics(id,season_plan_id,metric_key,metric_value,unit,source,"
                  + "source_event_id,target_value,tolerance,measured_at,canonical) "
                  + "select gen_random_uuid(),season_plan_id,metric_key,metric_value,unit,source,"
                  + "source_event_id,target_value,tolerance,measured_at,canonical "
                  + "from climate_metrics";
          case "23P01" ->
              "insert into season_plan_time_windows(id,season_plan_id,starts_at,ends_at) "
                  + "select gen_random_uuid(),season_plan_id,starts_at,ends_at "
                  + "from season_plan_time_windows";
          default -> throw new IllegalArgumentException(state);
        };
    var error = rejected(APP, sql, state);
    assertThat(error.getServerErrorMessage().getConstraint()).isEqualTo(constraint);
  }

  @ParameterizedTest(name = "TC-05-3 and TC-09-3: {0}")
  @ValueSource(strings = {APP, PROBE})
  void completedRitualAndCanonicalMetricRejectChangesByTrigger(String role) throws SQLException {
    for (String sql :
        List.of(
            "update ritual_sessions set completed_at='2030-03-01 09:03Z'",
            "delete from ritual_sessions")) {
      assertThat(rejected(role, sql, "P0001").getMessage())
          .contains("completed sessions are immutable");
    }
    for (String sql :
        List.of("update climate_metrics set metric_value=24", "delete from climate_metrics")) {
      assertThat(rejected(role, sql, "P0001").getMessage())
          .contains("climate metrics are immutable");
    }
  }

  @ParameterizedTest(name = "TC-16-2 and TC-18-1: {0}")
  @ValueSource(strings = {APP, PROBE})
  void distinguishMissingGrantsFromImmutabilityTriggers(String role) throws SQLException {
    String approved = " where id='00000000-0000-0000-0000-000000000004' and status='APPROVED'";
    for (String sql :
        List.of(
            "update season_report_versions set title='New', payload=jsonb_set(payload,'{title}',"
                + "'\"New\"')"
                + approved,
            "delete from season_report_versions" + approved,
            "truncate season_report_versions",
            "update audit_log_entries set comment='changed'",
            "delete from audit_log_entries",
            "truncate audit_log_entries")) {
      if (role.equals(APP)) {
        rejected(role, sql, "42501");
      } else {
        var error = rejected(role, sql, "P0001");
        assertThat(error.getServerErrorMessage().getMessage())
            .isEqualTo(
                sql.contains("season_report_versions")
                    ? "participation evidence is immutable"
                    : "audit_log_entries are immutable");
      }
    }
  }

  private static PSQLException rejected(String role, String sql, String state) throws SQLException {
    var before = snapshot(runtime);
    PSQLException error;
    try (var connection = login(role).getConnection();
        var command = connection.createStatement()) {
      connection.setAutoCommit(false);
      assertThat(currentUser(connection)).isEqualTo(role);
      try {
        error = assertThrows(PSQLException.class, () -> command.execute(sql), role + ": " + sql);
      } finally {
        connection.rollback();
      }
    }
    assertThat(error.getSQLState())
        .as("%s: %s (%s)", role, sql, error.getMessage())
        .isEqualTo(state);
    assertThat(snapshot(runtime)).as(sql).isEqualTo(before);
    return error;
  }

  @Test
  void metricPrecisionAndHistoryKeysMatchTheReleaseSchema() {
    String fields =
        """
        select column_name || ':' || data_type || ':' || is_nullable
        from information_schema.columns
        where table_schema='public' and table_name='climate_metrics'
          and column_name in ('id','metric_value','measured_at','source_event_id')
          and numeric_precision is null and numeric_scale is null
        """;
    assertThat(owner.queryForList(fields, String.class))
        .containsExactlyInAnyOrder(
            "id:uuid:NO",
            "metric_value:numeric:NO",
            "measured_at:timestamp with time zone:NO",
            "source_event_id:text:YES");
    String importKey =
        owner.queryForObject(
            "select indexdef from pg_indexes where schemaname='public' "
                + "and indexname='climate_metrics_import_key_unique'",
            String.class);
    assertThat(importKey).contains("UNIQUE INDEX", "(source, source_event_id) WHERE canonical");
    String reportKeys =
        """
        select pg_get_constraintdef(oid) from pg_constraint
        where conrelid='season_report_versions'::regclass and contype in ('p','f','u')
        """;
    assertThat(owner.queryForList(reportKeys, String.class))
        .containsExactlyInAnyOrder(
            "PRIMARY KEY (id, status)",
            "UNIQUE (season_plan_id, version, status)",
            "FOREIGN KEY (season_plan_id) REFERENCES season_plans(id) ON DELETE RESTRICT");
  }

  @Test
  void releaseTriggersAreEnabledAndUseTheExpectedGuard() {
    String guards =
        """
        select trigger_name || ':' || event_manipulation
        from information_schema.triggers
        where event_object_schema='public' and event_object_table='season_report_versions'
          and action_timing='BEFORE'
          and action_statement='EXECUTE FUNCTION protect_work_participation()'
        """;
    assertThat(owner.queryForList(guards, String.class))
        .containsExactlyInAnyOrder(
            "season_report_immutable:UPDATE", "season_report_immutable:DELETE");
    // PostgreSQL does not list TRUNCATE events in information_schema.triggers.
    String truncateGuard =
        """
        select pg_get_triggerdef(t.oid) from pg_trigger t join pg_proc f on f.oid=t.tgfoid
        where t.tgrelid='season_report_versions'::regclass and not t.tgisinternal
          and t.tgname='season_report_no_truncate' and f.proname='protect_work_participation'
        """;
    assertThat(owner.queryForObject(truncateGuard, String.class)).contains("BEFORE TRUNCATE ON");
    String enabled =
        """
        select tgname from pg_trigger
        where tgrelid in ('season_report_versions'::regclass,'ritual_sessions'::regclass,
            'climate_metrics'::regclass,'audit_log_entries'::regclass)
          and not tgisinternal and tgenabled='O'
        """;
    assertThat(owner.queryForList(enabled, String.class))
        .contains(
            "season_report_immutable",
            "season_report_no_truncate",
            "ritual_session_immutable",
            "climate_metrics_immutable",
            "audit_log_entries_no_update",
            "audit_log_entries_no_delete",
            "audit_log_entries_no_truncate");
  }

  @Test
  void reapplyingTheReleasePreservesEveryChangeSetAndControlRow() throws Exception {
    var expected = new ArrayList<String>();
    try (var scripts = Files.list(Path.of("src/main/resources/db/changelog/changes"))) {
      for (Path script : scripts.filter(p -> p.toString().endsWith(".sql")).sorted().toList()) {
        for (String line : Files.readAllLines(script)) {
          if (line.startsWith("--changeset ")) {
            expected.add(line.split("\\s+")[1]);
          }
        }
      }
    }
    assertThat(
            owner.queryForList("select author || ':' || id from databasechangelog", String.class))
        .doesNotHaveDuplicates()
        .containsExactlyInAnyOrderElementsOf(expected);
    var rows = snapshot(runtime);
    var history = historyWithoutLock();
    migrate();
    assertThat(historyWithoutLock()).isEqualTo(history);
    assertThat(snapshot(runtime)).isEqualTo(rows);
  }

  private static List<Map<String, Object>> historyWithoutLock() {
    assertThat(owner.queryForObject("select locked from databasechangeloglock", Boolean.class))
        .isFalse();
    return owner.queryForList("select * from databasechangelog order by orderexecuted");
  }

  @Test
  @DisplayName("TC-16-5: restore the archived report, plan, history, grants and audit together")
  void restoreArchiveFromTheSameSnapshotAsTheControlRead(TestReporter evidence) throws Exception {
    String user = postgres.getUsername();
    String target = "restored_archive";
    run("createdb", "-U", user, "-T", "template0", target);
    String url = postgres.getJdbcUrl().replace("/integrity", "/" + target);
    var restored = new JdbcTemplate(new DriverManagerDataSource(url, APP, "test-only"));
    assertThat(restored.queryForObject("select current_database()", String.class))
        .isEqualTo(target);
    assertThat(
            restored.queryForObject(
                "select count(*) from pg_tables where schemaname='public'", Integer.class))
        .isZero();
    Map<String, List<String>> original;
    String backup = "/tmp/archive.dump";
    try (var source = owner.getDataSource().getConnection()) {
      source.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
      source.setAutoCommit(false);
      var control = new JdbcTemplate(new SingleConnectionDataSource(source, true));
      var snapshotId = control.queryForObject("select pg_export_snapshot()", String.class);
      original = snapshot(control);
      evidence.publishEntry(
          Map.of(
              "snapshot", snapshotId,
              "source", postgres.getDatabaseName(),
              "target", target,
              "capturedAt", control.queryForObject("select now()::text", String.class),
              "lastChange",
                  control.queryForObject(
                      "select id from databasechangelog order by orderexecuted desc limit 1",
                      String.class)));
      run(
          "pg_dump",
          "-U",
          user,
          "-Fc",
          "--snapshot=" + snapshotId,
          "-f",
          backup,
          postgres.getDatabaseName());
      source.commit();
    }
    var checksum = run("sha256sum", backup);
    evidence.publishEntry("archiveSha256", checksum.strip());
    run("pg_restore", "-U", user, "--exit-on-error", "-d", target, backup);
    assertThat(run("sha256sum", backup)).isEqualTo(checksum);
    assertThat(snapshot(restored)).isEqualTo(original);
    assertArchive(restored);
    assertThat(
            restored.queryForObject(
                "select has_table_privilege(current_user, "
                    + "'audit_log_entries', 'UPDATE,DELETE,TRUNCATE')",
                Boolean.class))
        .isFalse();
  }

  private static String run(String... command) throws Exception {
    var result = postgres.execInContainer(command);
    assertThat(result.getExitCode()).as("%s: %s", command[0], result.getStderr()).isZero();
    return result.getStdout();
  }
}
