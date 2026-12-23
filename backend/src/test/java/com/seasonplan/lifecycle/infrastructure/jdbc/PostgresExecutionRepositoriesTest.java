package com.seasonplan.lifecycle.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.audit.application.AuditLogService;
import com.seasonplan.monitoring.adapter.out.persistence.JdbcClimateMetricRepository;
import com.seasonplan.monitoring.application.port.ClimateMetricRepository;
import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.notification.adapter.out.persistence.JdbcNotificationOutbox;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.response.adapter.out.persistence.JdbcCorrectionActionRepository;
import com.seasonplan.response.adapter.out.persistence.JdbcMagicIncidentRepository;
import com.seasonplan.response.application.port.CorrectionActionRepository;
import com.seasonplan.response.application.port.MagicIncidentRepository;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.ritual.adapter.out.persistence.JdbcRitualSessionRepository;
import com.seasonplan.ritual.application.port.RitualSessionRepository;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@org.springframework.test.annotation.DirtiesContext(
    classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@ActiveProfiles("test")
@Testcontainers
class PostgresExecutionRepositoriesTest {
  @org.springframework.beans.factory.annotation.Autowired
  private com.seasonplan.work.application.AssignmentConfirmationNotices assignmentNotices;

  /** Close workers and datasource before the Testcontainers afterAll callback stops PostgreSQL. */
  @org.junit.jupiter.api.AfterAll
  static void closeApplicationBeforeContainerStops(
      org.springframework.context.ConfigurableApplicationContext context) {
    assertThat(postgres.isRunning()).isTrue();
    // Evict through Spring so later test listeners do not access a closed cached context.
    new org.springframework.test.context.TestContextManager(PostgresExecutionRepositoriesTest.class)
        .getTestContext()
        .markApplicationContextDirty(
            org.springframework.test.annotation.DirtiesContext.HierarchyMode.EXHAUSTIVE);
    assertThat(context.isActive()).isFalse();
  }

  @Test
  void metricCursorLeaseRetriesAndRestartNeverAdvanceBeforeImportCommits() {
    UUID plan = plan();
    var now = java.time.Clock.fixed(TIME, java.time.ZoneOffset.UTC);
    var store = new com.seasonplan.monitoring.adapter.out.persistence.JdbcMetricImportJobs(jdbc);
    UUID job = UUID.randomUUID();
    store.ensure(job, plan, "sensor", 60, 5, TIME);
    var first = store.claim(TIME).orElseThrow();
    assertThat(store.claim(TIME)).isEmpty();
    assertThat(first.cursor()).isEmpty();
    var recovered = store.claim(TIME.plusSeconds(121)).orElseThrow();
    assertThat(recovered.token()).isNotEqualTo(first.token());
    assertThatThrownBy(
            () -> store.complete(recovered, "unsafe", "policy-v1", TIME.plusSeconds(122)))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> store.complete(first, "wrong", "policy-v1", TIME))
        .isInstanceOf(IllegalStateException.class);
    store.fail(recovered, TIME, "SOURCE_IMPORT_UNAVAILABLE");
    var later = java.time.Clock.fixed(TIME.plusSeconds(400), java.time.ZoneOffset.UTC);
    var source =
        org.mockito.Mockito.mock(
            com.seasonplan.monitoring.application.port.MetricSourceClient.class);
    var ingestion = org.mockito.Mockito.mock(com.seasonplan.monitoring.api.MetricIngestion.class);
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "explicit-test-system",
            Set.of(com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER));
    var policy =
        new com.seasonplan.monitoring.application.port.MetricSourcePolicy() {
          public String version() {
            return "test-source-v1";
          }

          public com.seasonplan.identity.api.CurrentActor authorize(UUID p, String name) {
            assertThat(p).isEqualTo(plan);
            assertThat(name).isEqualTo("sensor");
            return actor;
          }
        };
    var observation =
        new com.seasonplan.monitoring.api.MetricIngestion.Observation(
            "north",
            "sensor",
            "stable-event",
            "v1",
            "temperature",
            "CELSIUS",
            BigDecimal.TEN,
            TIME);
    org.mockito.Mockito.when(source.fetch(plan, "sensor", "", 5))
        .thenReturn(
            new com.seasonplan.monitoring.application.port.MetricSourceClient.Page(
                "metrics-v1-proposed", "sensor", "v1", plan, "next", List.of(observation)));
    org.mockito.Mockito.when(
            ingestion.importMetrics(
                org.mockito.ArgumentMatchers.eq(plan),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(actor)))
        .thenThrow(new IllegalStateException("local transaction failed"));
    var worker =
        new com.seasonplan.monitoring.application.MetricImportService(
            store, source, ingestion, transactions, audit, policy, later);
    assertThat(worker.runOne()).isTrue();
    assertThat(store.get(job).cursor()).isEmpty();
    org.mockito.Mockito.when(
            ingestion.importMetrics(
                org.mockito.ArgumentMatchers.eq(plan),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(actor)))
        .thenReturn(List.of());
    var restart =
        new com.seasonplan.monitoring.application.MetricImportService(
            new com.seasonplan.monitoring.adapter.out.persistence.JdbcMetricImportJobs(jdbc),
            source,
            ingestion,
            transactions,
            audit,
            policy,
            java.time.Clock.fixed(TIME.plusSeconds(1000), java.time.ZoneOffset.UTC));
    assertThat(restart.runOne()).isTrue();
    assertThat(store.get(job).cursor()).isEqualTo("next");
    assertThat(store.get(job).policyVersion()).isEqualTo("test-source-v1");
  }

  @Test
  void calendarEvidenceSurvivesRestartAndRejectsMutationAndMissingIdentity() {
    var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
    var store =
        new com.seasonplan.reference.adapter.out.persistence.JdbcCalendarEvidenceRepository(
            jdbc, mapper);
    var request =
        new com.seasonplan.reference.api.CalendarRequest(
            "SPRING", List.of("north"), List.of(), java.util.Map.of(), java.util.Map.of());
    var evidence =
        new com.seasonplan.reference.api.CalendarEvidence(
            "calendar-v1-proposed",
            "rules-v1",
            "snapshot-1",
            request,
            TIME,
            TIME,
            TIME.plusSeconds(60),
            List.of());
    var receipt =
        new com.seasonplan.reference.api.ReferenceData.Receipt(
            UUID.randomUUID(), evidence, "test-freshness-v1", TIME);
    store.insert(receipt);
    assertThat(store.territories(10, 0))
        .anySatisfy(
            t -> {
              assertThat(t.id()).isEqualTo("north");
              assertThat(t.evidenceId()).isEqualTo(receipt.id());
              assertThat(t.ruleVersion()).isEqualTo("rules-v1");
            });
    assertThat(
            new com.seasonplan.reference.adapter.out.persistence.JdbcCalendarEvidenceRepository(
                    jdbc, mapper)
                .find(receipt.id()))
        .contains(receipt);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update calendar_validation_evidence set payload=payload where id=?",
                    receipt.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThatThrownBy(
            () -> jdbc.update("delete from calendar_validation_evidence where id=?", receipt.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into calendar_validation_evidence(id,payload) values (?, '{}'::jsonb)",
                    UUID.randomUUID()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Test
  void activeReportingCompletesAtomicallyAndRejectsStaleSourcesThroughHttp() throws Exception {
    UUID id = plan();
    jdbc.update(
        "update season_plans set "
            + "status='ACTIVE',"
            + "target_climate_metrics='{\"temperature\":20}'::jsonb where "
            + "id=?",
        id);
    var seasons = new com.seasonplan.season.application.SeasonQueryService(planRepository);
    var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
    var repository =
        new com.seasonplan.reporting.adapter.out.persistence.JdbcSeasonReportRepository(
            jdbc, mapper);
    var ritualPort = org.mockito.Mockito.mock(com.seasonplan.ritual.api.RitualQueries.class);
    org.mockito.Mockito.when(ritualPort.forPlan(id))
        .thenReturn(
            List.of(
                RitualSession.start(
                        UUID.randomUUID(),
                        id,
                        1,
                        "coordinator",
                        TIME,
                        List.of(new RitualSession.Participant("fairy", "LEAD", TIME)))
                    .succeed(TIME)));
    var metricPort = org.mockito.Mockito.mock(com.seasonplan.monitoring.api.MetricQueries.class);
    org.mockito.Mockito.when(metricPort.forPlan(id))
        .thenReturn(
            List.of(
                new ClimateMetric(
                    UUID.randomUUID(),
                    id,
                    "sensor",
                    "one",
                    MetricDefinition.TEMPERATURE,
                    new BigDecimal("20"),
                    new BigDecimal("20"),
                    new BigDecimal("2"),
                    null,
                    TIME)));
    var responsePort = org.mockito.Mockito.mock(com.seasonplan.response.api.ResponseQueries.class);
    org.mockito.Mockito.when(responsePort.incidentsForPlan(id)).thenReturn(List.of());
    org.mockito.Mockito.when(responsePort.correctionsForPlan(id)).thenReturn(List.of());
    var pollenPort = org.mockito.Mockito.mock(com.seasonplan.pollen.api.PollenOperations.class);
    UUID reserve = UUID.randomUUID();
    org.mockito.Mockito.when(pollenPort.usage(id))
        .thenReturn(
            java.util.Optional.of(
                new com.seasonplan.pollen.domain.PollenUsage(
                    reserve, BigDecimal.TEN, BigDecimal.ONE, "one")));
    var exporter = new com.seasonplan.reporting.adapter.out.export.SnapshotReportExporter();
    var owner =
        new com.seasonplan.reporting.application.SeasonReportService(
            seasons,
            lifecycle,
            p ->
                List.of(
                    new com.seasonplan.reporting.domain.SeasonReport.TaskResult(
                        UUID.nameUUIDFromBytes("work".getBytes()), "Work", true)),
            ritualPort,
            metricPort,
            responsePort,
            pollenPort,
            repository,
            p -> "test-v1",
            exporter,
            transactions,
            audit,
            java.time.Clock.systemUTC());
    var sequence =
        new com.seasonplan.reporting.application.port.ReportSequencingPolicy() {
          public String version() {
            return "explicit-test-combined-v1";
          }

          public void requireApproval(
              com.seasonplan.season.api.SeasonFacts plan,
              com.seasonplan.reporting.domain.SeasonReport report,
              com.seasonplan.identity.api.CurrentActor actor) {}
        };
    var unavailable = new com.seasonplan.reporting.application.UnavailableReportPolicies();
    var kpi = org.mockito.Mockito.mock(com.seasonplan.reporting.application.port.KpiPolicy.class);
    org.mockito.Mockito.when(kpi.version()).thenReturn("test-kpi-v1");
    org.mockito.Mockito.when(kpi.calculate(org.mockito.ArgumentMatchers.any()))
        .thenAnswer(
            call -> {
              var snapshot =
                  (com.seasonplan.reporting.domain.SeasonReport.Snapshot) call.getArgument(0);
              var totals = snapshot.kpis();
              String role = snapshot.rituals().get(0).participants().get(0).role();
              return new com.seasonplan.reporting.domain.SeasonReport.Kpis(
                  totals.pollenVariance(),
                  totals.consumptionRatio(),
                  totals.incidentCounts(),
                  totals.meanDeviation(),
                  totals.criticalDeviationCount(),
                  totals.ritualSuccessRate(),
                  List.of(
                      new com.seasonplan.reporting.domain.SeasonReport.RoleKpi(
                          role, "attendance", BigDecimal.ONE, "count")));
            });
    var api =
        new com.seasonplan.reporting.application.SeasonReportingService(
            owner,
            repository,
            seasons,
            transactions,
            audit,
            java.time.Clock.systemUTC(),
            kpi,
            unavailable,
            sequence,
            exporter);
    var guardian =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "guardian",
            Set.of(com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN));
    var actors = org.mockito.Mockito.mock(com.seasonplan.identity.api.CurrentActorProvider.class);
    org.mockito.Mockito.when(actors.currentActor()).thenReturn(guardian);
    var mvc =
        org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new com.seasonplan.workflows.adapter.in.web.ReportingController(api, actors))
            .setControllerAdvice(
                new com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler())
            .build();
    // TC-12-7: the chief cannot complete with just one open correction and no incident.
    var correction =
        CorrectionAction.open(
            UUID.randomUUID(),
            id,
            null,
            "open-1",
            "Cool grove",
            "balancer",
            TIME.plusSeconds(3600));
    org.mockito.Mockito.when(responsePort.correctionsForPlan(id)).thenReturn(List.of(correction));
    var blocked = api.generate(id, "Open correction", guardian);
    assertThat(blocked.blockers()).containsExactly("completed-corrections");
    var originalHistory = audit.entriesFor(id);
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                "/season-plans/{id}/reports/{report}/approve", id, blocked.id()))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                .isBadRequest())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.errors.completion[0]")
                .value("completed-corrections"));
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    assertThat(repository.latestApproved(id)).isEmpty();
    assertThat(audit.entriesFor(id)).isEqualTo(originalHistory);
    org.mockito.Mockito.when(responsePort.correctionsForPlan(id)).thenReturn(List.of());

    var draft = api.generate(id, "Correction results", guardian);
    org.mockito.Mockito.when(pollenPort.usage(id))
        .thenReturn(
            java.util.Optional.of(
                new com.seasonplan.pollen.domain.PollenUsage(
                    reserve, BigDecimal.TEN, BigDecimal.ONE, "two")));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                "/season-plans/" + id + "/reports/" + draft.id() + "/approve"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                .isBadRequest());
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    var current = api.generate(id, "Current results", guardian);
    var failedAudit = org.mockito.Mockito.mock(com.seasonplan.audit.api.AuditTrail.class);
    org.mockito.Mockito.when(
            failedAudit.append(
                org.mockito.ArgumentMatchers.eq(id),
                org.mockito.ArgumentMatchers.eq(AuditAction.SEASON_PLAN_COMPLETED),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()))
        .thenThrow(new IllegalStateException("completion audit failed"));
    var failedLifecycle =
        new com.seasonplan.season.application.SeasonLifecycleService(
            planRepository, transactions, failedAudit, java.time.Clock.systemUTC());
    var failedOwner =
        new com.seasonplan.reporting.application.SeasonReportService(
            seasons,
            failedLifecycle,
            p -> current.snapshot().tasks(),
            ritualPort,
            metricPort,
            responsePort,
            pollenPort,
            repository,
            p -> "test-v1",
            exporter,
            transactions,
            audit,
            java.time.Clock.systemUTC());
    int beforeAudit = audit.entriesFor(id).size();
    assertThatThrownBy(
            () ->
                failedOwner.approveAndComplete(
                    id,
                    current.id(),
                    com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN,
                    "guardian",
                    "explicit-test-combined-v1"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(repository.latestApproved(id)).isEmpty();
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    assertThat(audit.entriesFor(id)).hasSize(beforeAudit);
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                "/season-plans/" + id + "/reports/" + current.id() + "/approve"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.COMPLETED);
    var restarted =
        new com.seasonplan.reporting.adapter.out.persistence.JdbcSeasonReportRepository(
            jdbc, mapper);
    assertThat(restarted.latestApproved(id).orElseThrow().snapshot()).isEqualTo(current.snapshot());
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update season_report_versions set title='rewrite' where id=?", current.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    try (var pdf =
        org.apache.pdfbox.Loader.loadPDF(
            api.export(
                    id,
                    current.version(),
                    com.seasonplan.reporting.api.SeasonReporting.Format.PDF,
                    guardian)
                .content())) {
      assertThat(pdf.getNumberOfPages()).isPositive();
    }
    org.mockito.Mockito.when(kpi.version())
        .thenThrow(new com.seasonplan.reporting.api.ReportPolicyUnavailableException());
    assertThat(api.kpis(id, current.version(), guardian).consumptionRatio())
        .isEqualByComparingTo("0.1");
    assertThat(api.kpis(id, current.version(), guardian).roleKpis())
        .containsExactly(
            new com.seasonplan.reporting.domain.SeasonReport.RoleKpi(
                "LEAD", "attendance", BigDecimal.ONE, "count"));
    var frozen = restarted.latestApproved(id).orElseThrow().kpiEvidence();
    assertThat(frozen.policyVersion()).isEqualTo("test-kpi-v1");
    assertThat(frozen.values().roleKpis())
        .isEqualTo(api.kpis(id, current.version(), guardian).roleKpis());
    assertThat(
            new String(
                api.export(
                        id,
                        current.version(),
                        com.seasonplan.reporting.api.SeasonReporting.Format.HTML,
                        guardian)
                    .content(),
                java.nio.charset.StandardCharsets.UTF_8))
        .contains("test-kpi-v1", "Role KPI LEAD / attendance: 1 count");
    try (var pdf =
        org.apache.pdfbox.Loader.loadPDF(
            api.export(
                    id,
                    current.version(),
                    com.seasonplan.reporting.api.SeasonReporting.Format.PDF,
                    guardian)
                .content())) {
      assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf))
          .contains("Role KPI LEAD / attendance: 1 count");
    }
  }

  @Test
  void reportingDraftHistorySurvivesRestartAndRejectsMutation() {
    UUID plan = UUID.randomUUID();
    jdbc.update(
        "insert into "
            + "season_plans(id,season_type,status,"
            + "natural_phenomenon_parameters,target_climate_metrics,"
            + "created_by,updated_by) values "
            + "(?,'SPRING','ACTIVE','{}','{}','test','test')",
        plan);
    var snapshot =
        new com.seasonplan.reporting.domain.SeasonReport.Snapshot(
            "SPRING",
            "v1",
            List.of(),
            java.util.Map.of(),
            java.util.Map.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null);
    var draft =
        new com.seasonplan.reporting.domain.SeasonReport(
            UUID.randomUUID(),
            plan,
            1,
            "History",
            snapshot,
            snapshot.blockers(),
            com.seasonplan.reporting.domain.SeasonReport.Status.DRAFT,
            "test",
            Instant.parse("2026-01-01T00:00:00Z"),
            null,
            null);
    var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
    var repository =
        new com.seasonplan.reporting.adapter.out.persistence.JdbcSeasonReportRepository(
            jdbc, mapper);
    repository.saveDraft(draft);
    var restarted =
        new com.seasonplan.reporting.adapter.out.persistence.JdbcSeasonReportRepository(
            jdbc, mapper);
    assertThat(restarted.history(plan)).containsExactly(draft);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into "
                        + "season_report_versions(id,season_plan_id,version,title,status,"
                        + "season_type,payload) select "
                        + "?,season_plan_id,2,title,status,season_type,"
                        + "jsonb_set(payload-'id','{version}','2'::jsonb) from "
                        + "season_report_versions where id=?",
                    UUID.randomUUID(),
                    draft.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update season_report_versions set title='changed' where id=?", draft.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbc.execute(
                    "set role seasonplan_runtime; delete from season_report_versions; reset role"))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    jdbc.execute("reset role");
    assertThatThrownBy(
            () ->
                transactions.execute(
                    plan,
                    () -> {
                      repository.saveDraft(
                          new com.seasonplan.reporting.domain.SeasonReport(
                              UUID.randomUUID(),
                              plan,
                              2,
                              "Rollback",
                              snapshot,
                              snapshot.blockers(),
                              com.seasonplan.reporting.domain.SeasonReport.Status.DRAFT,
                              "test",
                              draft.createdAt(),
                              null,
                              null));
                      throw new IllegalStateException("audit failed");
                    }))
        .isInstanceOf(IllegalStateException.class);
    assertThat(restarted.history(plan)).containsExactly(draft);
  }

  @Container
  static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:14");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", postgres::getUsername);
    registry.add("spring.datasource.password", postgres::getPassword);
    registry.add("spring.liquibase.user", postgres::getUsername);
    registry.add("spring.liquibase.password", postgres::getPassword);
    registry.add("seasonplan.incident-rules.version", () -> "test-v1");
    for (var type : MagicIncident.Type.values()) {
      registry.add("seasonplan.incident-rules.severity." + type.name(), () -> "HIGH");
    }
    registry.add("seasonplan.execution-rules.version", () -> "test-v1");
    registry.add("seasonplan.execution-rules.required-events", () -> "LAUNCH");
    for (String metric : List.of("temperature", "humidity", "pollen_density")) {
      registry.add("seasonplan.execution-rules.metrics." + metric + ".tolerance", () -> "2");
      registry.add("seasonplan.execution-rules.metrics." + metric + ".owner", () -> "owner");
      registry.add(
          "seasonplan.execution-rules.metrics." + metric + ".response-seconds", () -> "3600");
    }
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired ClimateMetricRepository metrics;
  @Autowired MagicIncidentRepository incidents;
  @Autowired CorrectionActionRepository actions;
  @Autowired RitualSessionRepository rituals;
  @Autowired CommandTransaction transactions;
  @Autowired AuditLogService audit;
  @Autowired JdbcNotificationOutbox outbox;
  @Autowired com.seasonplan.monitoring.application.MonitoringService monitoring;
  @Autowired com.seasonplan.ritual.application.RitualService ritualService;
  @Autowired com.seasonplan.response.application.IncidentResponseService incidentService;
  @Autowired com.seasonplan.ritual.api.RitualReadinessChecker readiness;
  @Autowired com.seasonplan.season.application.SeasonPlanService seasonPlans;

  @Autowired
  com.seasonplan.reference.adapter.out.configuration.ConfiguredExecutionRules configuredRules;

  @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;
  private static final Instant TIME = Instant.parse("2026-01-02T03:04:05.123456789Z");

  @Autowired com.seasonplan.work.api.AssignmentParticipation participation;

  @Test
  void selfConfirmationPersistsTrustedActorAndReplayKeepsOriginalEvidence() throws Exception {
    UUID plan = plan();
    UUID account = UUID.randomUUID();
    jdbc.update(
        "insert into users(id, username, display_name) values (?, ?, 'Participant')",
        account,
        "u" + account.toString().replace("-", ""));
    jdbc.update(
        "insert into work_participant_accounts(participant_id, "
            + "account_id) values ('linked-fairy', ?)",
        account);
    jdbc.update(
        "update season_plans set status = 'APPROVED', execution_rules "
            + "= cast(? as jsonb) where id = ?",
        mapper.writeValueAsString(configuredRules.snapshot()),
        plan);
    var task =
        new com.seasonplan.work.domain.MagicTask(
            "task",
            "description",
            "talent",
            new com.seasonplan.shared.domain.TimeWindow(
                java.time.LocalDateTime.of(2026, 1, 1, 10, 0),
                java.time.LocalDateTime.of(2026, 1, 1, 11, 0)),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WEATHER");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(plan);
    taskRepository.save(task, "coordinator");
    var assignment =
        new com.seasonplan.work.domain.FairyAssignment(
            UUID.randomUUID(),
            task.id(),
            "linked-fairy",
            "LEAD",
            "talent",
            com.seasonplan.work.domain.AssignmentStatus.PROPOSED);
    assignmentRepository.save(assignment, "coordinator");
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            account,
            "participant",
            Set.of(com.seasonplan.identity.api.ActorRole.FAIRY_PARTICIPANT));
    var confirmed = participation.confirm(task.id(), assignment.id(), actor);
    assertThat(confirmed.status()).isEqualTo(com.seasonplan.work.domain.AssignmentStatus.CONFIRMED);
    assertThat(confirmed.confirmedAt()).isNotNull();
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update fairy_assignments set talent = 'forged' where id = ?", assignment.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);

    assertThat(participation.confirm(task.id(), assignment.id(), actor)).isEqualTo(confirmed);
    assertThat(assignmentRepository.findByMagicTaskId(task.id()).get(0).confirmedAt())
        .isEqualTo(confirmed.confirmedAt());
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'FAIRY_PARTICIPATION_CONFIRMED' and actor_id = "
                    + "?",
                Integer.class,
                plan,
                account.toString()))
        .isEqualTo(1);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update work_participation_confirmations set actor_id = "
                        + "'forged' where assignment_id = ?",
                    assignment.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    jdbc.update("update season_plans set status = 'COMPLETED' where id = ?", plan);
    assertThatThrownBy(() -> participation.confirm(task.id(), assignment.id(), actor))
        .isInstanceOf(DomainValidationException.class);
  }

  @Autowired com.seasonplan.season.api.SeasonQueries seasonFacts;
  @Autowired com.seasonplan.work.api.AssignmentReplanning replanning;
  @Autowired com.seasonplan.work.api.ParticipantQueries participants;
  @Autowired com.seasonplan.work.application.port.AssignmentReplacementRepository replacements;

  @Test
  void replacementPersistsHistoryAndRejectsChangedReplay() throws Exception {
    UUID plan = plan();
    jdbc.update(
        "update season_plans set status = 'APPROVED', execution_rules "
            + "= cast(? as jsonb) where id = ?",
        mapper.writeValueAsString(configuredRules.snapshot()),
        plan);
    String participant = "replacement-" + UUID.randomUUID();
    jdbc.update(
        "insert into work_participants(id, display_name) values (?, 'Replacement')", participant);
    jdbc.update(
        "insert into work_participant_talents(participant_id, talent) values (?, 'water')",
        participant);
    jdbc.update(
        "insert into work_participant_availability(participant_id, "
            + "starts_at, ends_at) values (?, '2026-01-01 00:00', "
            + "'2026-01-02 00:00')",
        participant);
    assertThat(participants.get(participant).talents()).containsExactly("water");
    var task =
        new com.seasonplan.work.domain.MagicTask(
            "task",
            "description",
            "water",
            new com.seasonplan.shared.domain.TimeWindow(
                java.time.LocalDateTime.of(2026, 1, 1, 10, 0),
                java.time.LocalDateTime.of(2026, 1, 1, 11, 0)),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WEATHER");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(plan);
    taskRepository.save(task, "coordinator");
    var old =
        new com.seasonplan.work.domain.FairyAssignment(
            UUID.randomUUID(),
            task.id(),
            "original-" + UUID.randomUUID(),
            "LEAD",
            "water",
            com.seasonplan.work.domain.AssignmentStatus.CONFIRMED,
            TIME);
    assignmentRepository.save(old, "coordinator");
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "coordinator",
            Set.of(com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR));
    var command =
        new com.seasonplan.work.api.ReplacementRequest(
            UUID.randomUUID(), task.id(), old.id(), participant);
    assertThatThrownBy(() -> replanning.replace(command, actor))
        .isInstanceOf(DomainValidationException.class);
    var policy =
        new com.seasonplan.work.application.port.AssignmentReplacementPolicy() {
          public String version() {
            return "test-approved-v1";
          }

          public void require(com.seasonplan.identity.api.CurrentActor caller) {}
        };
    var service =
        new com.seasonplan.work.application.AssignmentReplanningService(
            taskRepository,
            assignmentRepository,
            replacements,
            participants,
            seasonFacts,
            audit,
            transactions,
            java.time.Clock.systemUTC(),
            policy,
            assignmentNotices);
    var failedAudit = org.mockito.Mockito.mock(com.seasonplan.audit.api.AuditTrail.class);
    org.mockito.Mockito.when(
            failedAudit.appendForObject(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()))
        .thenThrow(new IllegalStateException("audit unavailable"));
    var failing =
        new com.seasonplan.work.application.AssignmentReplanningService(
            taskRepository,
            assignmentRepository,
            replacements,
            participants,
            seasonFacts,
            failedAudit,
            transactions,
            java.time.Clock.systemUTC(),
            policy,
            assignmentNotices);
    assertThatThrownBy(() -> failing.replace(command, actor))
        .isInstanceOf(IllegalStateException.class);
    assertThat(assignmentRepository.findByMagicTaskId(task.id())).hasSize(1);
    assertThat(replacements.find(command.operationId())).isEmpty();
    var pool = Executors.newFixedThreadPool(2);
    com.seasonplan.work.api.ReplacementFacts result;
    try {
      var first = pool.submit(() -> service.replace(command, actor));
      var second = pool.submit(() -> service.replace(command, actor));
      result = first.get(20, TimeUnit.SECONDS);
      assertThat(second.get(20, TimeUnit.SECONDS)).isEqualTo(result);
    } finally {
      pool.shutdownNow();
    }
    assertThat(service.replace(command, actor)).isEqualTo(result);
    assertThatThrownBy(
            () ->
                service.replace(
                    new com.seasonplan.work.api.ReplacementRequest(
                        command.operationId(), task.id(), old.id(), "different"),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    var history = assignmentRepository.findByMagicTaskId(task.id());
    assertThat(history).hasSize(2);
    assertThat(
            history.stream()
                .filter(a -> a.id().equals(old.id()))
                .findFirst()
                .orElseThrow()
                .confirmedAt())
        .isEqualTo(com.seasonplan.shared.domain.ExecutionTime.canonical(TIME));
    assertThat(
            history.stream()
                .filter(a -> a.id().equals(result.newAssignmentId()))
                .findFirst()
                .orElseThrow()
                .status())
        .isEqualTo(com.seasonplan.work.domain.AssignmentStatus.PROPOSED);
    assertThat(assignmentRepository.findConfirmedByFairyId(old.fairyId())).isEmpty();
    assertThat(readiness.inspect(plan).blockers()).contains("assignment:" + task.id());
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update fairy_assignments set fairy_id = 'forged' where id = ?", old.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "delete from work_assignment_replacements where operation_id = ?",
                    command.operationId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Autowired com.seasonplan.work.api.WorkExecution execution;
  @Autowired com.seasonplan.work.application.port.WorkExecutionRepository executionRepository;

  @Test
  void executionRecordsRealFactsAndCompletionWithoutMandatoryNarrative() throws Exception {
    UUID plan = plan();
    jdbc.update(
        "update season_plans set status = 'ACTIVE', execution_rules = "
            + "cast(? as jsonb) where id = ?",
        mapper.writeValueAsString(configuredRules.snapshot()),
        plan);
    var task =
        new com.seasonplan.work.domain.MagicTask(
            "task",
            "description",
            "water",
            new com.seasonplan.shared.domain.TimeWindow(
                java.time.LocalDateTime.of(2026, 1, 1, 10, 0),
                java.time.LocalDateTime.of(2026, 1, 1, 11, 0)),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WEATHER");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(plan);
    taskRepository.save(task, "coordinator");
    assignmentRepository.save(
        new com.seasonplan.work.domain.FairyAssignment(
            UUID.randomUUID(),
            task.id(),
            "executor",
            "LEAD",
            "water",
            com.seasonplan.work.domain.AssignmentStatus.CONFIRMED,
            TIME),
        "coordinator");
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "coordinator",
            Set.of(com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR));
    var command =
        new com.seasonplan.work.api.ExecutionRequest(
            UUID.randomUUID(), task.id(), com.seasonplan.work.api.ExecutionKind.COMPLETE, null);
    assertThatThrownBy(() -> execution.record(command, actor))
        .isInstanceOf(com.seasonplan.identity.api.AccessDeniedForRoleException.class);
    var policy =
        new com.seasonplan.work.application.port.WorkExecutionPolicy() {
          public String version() {
            return "test-approved-v1";
          }

          public void require(
              com.seasonplan.identity.api.CurrentActor caller,
              com.seasonplan.work.api.ExecutionRequest request) {}
        };
    var service =
        new com.seasonplan.work.application.WorkExecutionService(
            taskRepository,
            assignmentRepository,
            executionRepository,
            seasonFacts,
            audit,
            transactions,
            java.time.Clock.systemUTC(),
            policy);
    var start =
        new com.seasonplan.work.api.ExecutionRequest(
            UUID.randomUUID(), task.id(), com.seasonplan.work.api.ExecutionKind.START, null);
    var started = service.record(start, actor);
    assertThat(service.record(start, actor)).isEqualTo(started);
    assertThatThrownBy(
            () ->
                service.record(
                    new com.seasonplan.work.api.ExecutionRequest(
                        UUID.randomUUID(),
                        task.id(),
                        com.seasonplan.work.api.ExecutionKind.START,
                        null),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                service.record(
                    new com.seasonplan.work.api.ExecutionRequest(
                        UUID.randomUUID(),
                        task.id(),
                        com.seasonplan.work.api.ExecutionKind.RESULT,
                        " "),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    var result =
        service.record(
            new com.seasonplan.work.api.ExecutionRequest(
                UUID.randomUUID(),
                task.id(),
                com.seasonplan.work.api.ExecutionKind.RESULT,
                "Actual work observation"),
            actor);
    var failedAudit = org.mockito.Mockito.mock(com.seasonplan.audit.api.AuditTrail.class);
    org.mockito.Mockito.when(
            failedAudit.appendForObject(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()))
        .thenThrow(new IllegalStateException("audit unavailable"));
    var failing =
        new com.seasonplan.work.application.WorkExecutionService(
            taskRepository,
            assignmentRepository,
            executionRepository,
            seasonFacts,
            failedAudit,
            transactions,
            java.time.Clock.systemUTC(),
            policy);
    assertThatThrownBy(() -> failing.record(command, actor))
        .isInstanceOf(IllegalStateException.class);
    assertThat(taskRepository.findById(task.id()).orElseThrow().status())
        .isEqualTo(com.seasonplan.work.domain.MagicTaskStatus.READY);
    assertThat(executionRepository.find(command.operationId())).isEmpty();
    var fact = service.record(command, actor);
    assertThat(fact.actorId()).isEqualTo(actor.userId().toString());
    assertThat(fact.participants())
        .extracting(com.seasonplan.work.api.AssignmentFacts::fairyId)
        .containsExactly("executor");
    assertThat(fact.recordedAt()).isNotNull();
    assertThat(fact.request().result()).isNull();
    assertThat(service.record(command, actor)).isEqualTo(fact);
    assertThat(taskRepository.findById(task.id()).orElseThrow().status())
        .isEqualTo(com.seasonplan.work.domain.MagicTaskStatus.COMPLETED);
    assertThat(execution.history(task.id())).containsExactly(started, result, fact);
    assertThatThrownBy(
            () ->
                service.record(
                    new com.seasonplan.work.api.ExecutionRequest(
                        command.operationId(), task.id(), command.kind(), "changed"),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "delete from work_execution_events where operation_id = ?",
                    command.operationId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Autowired com.seasonplan.work.api.ParticipantProvisioning provisioning;

  @Autowired
  com.seasonplan.work.application.port.ParticipantProvisionRepository participantProvisions;

  @Test
  void provisionedDirectoryKeepsTrustedLinkAndNoRoleDerivedTalent() {
    var actor =
        new com.seasonplan.identity.api.CurrentActor(UUID.randomUUID(), "operator", Set.of());
    var facts =
        new com.seasonplan.work.api.ParticipantFacts(
            "provision-" + UUID.randomUUID(),
            "Participant",
            Set.of("water"),
            List.of(
                new com.seasonplan.shared.domain.TimeWindow(
                    java.time.LocalDateTime.of(2026, 1, 1, 0, 0),
                    java.time.LocalDateTime.of(2026, 1, 2, 0, 0))));
    assertThatThrownBy(() -> provisioning.provision(facts, null, actor))
        .isInstanceOf(com.seasonplan.identity.api.AccessDeniedForRoleException.class);
    var policy =
        new com.seasonplan.work.application.port.ParticipantProvisionPolicy() {
          public String version() {
            return "test-approved-v1";
          }

          public void require(com.seasonplan.identity.api.CurrentActor caller) {}
        };
    var service =
        new com.seasonplan.work.application.ParticipantProvisionService(
            participantProvisions,
            transactions,
            java.time.Clock.systemUTC(),
            policy,
            audit,
            assignmentRepository);
    assertThat(service.provision(facts, null, actor)).isEqualTo(facts);
    assertThat(participants.get(facts.id())).isEqualTo(facts);
    assertThat(participants.find("water", 100, 0)).contains(facts);
    assertThatThrownBy(() -> service.provision(facts, null, actor))
        .isInstanceOf(com.seasonplan.work.api.ParticipantProvisionConflictException.class);
  }

  @Test
  void participantRegistrationCannotClaimExistingAssignmentHistory() throws Exception {
    String id = "legacy-registration-" + UUID.randomUUID();
    proposedTask(id);
    var coordinator =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "coordinator",
            Set.of(com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR));
    UUID accountId = UUID.randomUUID();
    jdbc.update(
        "insert into users(id, username, display_name) values (?, ?, 'Participant')",
        accountId,
        "u" + accountId.toString().replace("-", ""));
    jdbc.update("insert into user_roles(user_id, role) values (?, 'FAIRY_PARTICIPANT')", accountId);
    var facts =
        new com.seasonplan.work.api.ParticipantFacts(
            id,
            "Participant",
            Set.of("water"),
            List.of(
                new com.seasonplan.shared.domain.TimeWindow(
                    java.time.LocalDateTime.of(2026, 1, 1, 0, 0),
                    java.time.LocalDateTime.of(2026, 1, 2, 0, 0))));
    assertThatThrownBy(() -> provisioning.provision(facts, accountId, coordinator))
        .isInstanceOf(com.seasonplan.work.api.ParticipantProvisionConflictException.class);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from work_participant_accounts where account_id = ?",
                Integer.class,
                accountId))
        .isZero();
  }

  @Autowired com.seasonplan.work.api.WorkTaskQueries taskQueries;

  @Test
  void taskQueriesProjectMissingRequiredCategoriesAndKeepHistoricalCompletion() throws Exception {
    UUID plan = plan();
    jdbc.update(
        "update season_plans set execution_rules = cast(? as jsonb) where id = ?",
        mapper.writeValueAsString(configuredRules.snapshot()),
        plan);
    var task =
        new com.seasonplan.work.domain.MagicTask(
            "historical",
            "description",
            "water",
            new com.seasonplan.shared.domain.TimeWindow(
                java.time.LocalDateTime.of(2026, 1, 1, 10, 0),
                java.time.LocalDateTime.of(2026, 1, 1, 11, 0)),
            com.seasonplan.work.domain.MagicTaskStatus.COMPLETED,
            "WEATHER");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(plan);
    taskRepository.save(task, "legacy");
    assertThat(taskQueries.requiredWork(plan))
        .contains(new com.seasonplan.work.api.RequiredWorkFacts(task.id(), "WEATHER", true));
    assertThat(
            taskQueries.search(
                plan, com.seasonplan.work.domain.MagicTaskStatus.COMPLETED, "water", null, 10, 0))
        .extracting(com.seasonplan.work.api.TaskFacts::id)
        .containsExactly(task.id());
    assertThat(taskQueries.search(plan, null, "other", null, 10, 0)).isEmpty();
    assertThat(execution.history(task.id())).isEmpty();
  }

  @Autowired com.seasonplan.work.application.port.ParticipantAccountLink accountLinks;

  private record ParticipationFixture(UUID taskId, UUID assignmentId) {}

  private ParticipationFixture proposedTask(String participant) throws Exception {
    UUID plan = plan();
    jdbc.update(
        "update season_plans set status = 'APPROVED', execution_rules "
            + "= cast(? as jsonb) where id = ?",
        mapper.writeValueAsString(configuredRules.snapshot()),
        plan);
    var task =
        new com.seasonplan.work.domain.MagicTask(
            "task",
            "",
            "water",
            new com.seasonplan.shared.domain.TimeWindow(
                java.time.LocalDateTime.of(2026, 1, 1, 10, 0),
                java.time.LocalDateTime.of(2026, 1, 1, 11, 0)),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WEATHER");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(plan);
    taskRepository.save(task, "coordinator");
    var a =
        new com.seasonplan.work.domain.FairyAssignment(
            UUID.randomUUID(),
            task.id(),
            participant,
            "LEAD",
            "water",
            com.seasonplan.work.domain.AssignmentStatus.PROPOSED);
    assignmentRepository.save(a, "coordinator");
    return new ParticipationFixture(task.id(), a.id());
  }

  private com.seasonplan.identity.api.CurrentActor linkedActor(String participant) {
    UUID account = UUID.randomUUID();
    jdbc.update(
        "insert into users(id, username, display_name) values (?, ?, 'Participant')",
        account,
        "u" + account.toString().replace("-", ""));
    jdbc.update(
        "insert into work_participant_accounts(participant_id, account_id) values (?, ?)",
        participant,
        account);
    return new com.seasonplan.identity.api.CurrentActor(
        account, "participant", Set.of(com.seasonplan.identity.api.ActorRole.FAIRY_PARTICIPANT));
  }

  @Test
  void crossSeasonConfirmationRaceAllowsOnlyOneOverlappingAssignment() throws Exception {
    String participant = "race-" + UUID.randomUUID();
    var actor = linkedActor(participant);
    var first = proposedTask(participant);
    var second = proposedTask(participant);
    var start = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(2);
    try {
      var one =
          pool.submit(
              () -> {
                start.await();
                try {
                  participation.confirm(first.taskId(), first.assignmentId(), actor);
                  return true;
                } catch (DomainValidationException denied) {
                  return false;
                }
              });
      var two =
          pool.submit(
              () -> {
                start.await();
                try {
                  participation.confirm(second.taskId(), second.assignmentId(), actor);
                  return true;
                } catch (DomainValidationException denied) {
                  return false;
                }
              });
      start.countDown();
      assertThat(List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
      assertThat(assignmentRepository.findConfirmedByFairyId(participant)).hasSize(1);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void confirmationAuditFailureRollsBackAssignmentAndDurableEvidence() throws Exception {
    String participant = "rollback-" + UUID.randomUUID();
    var actor = linkedActor(participant);
    var fixture = proposedTask(participant);
    var failedAudit = org.mockito.Mockito.mock(com.seasonplan.audit.api.AuditTrail.class);
    org.mockito.Mockito.when(
            failedAudit.appendForObject(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()))
        .thenThrow(new IllegalStateException("audit unavailable"));
    var service =
        new com.seasonplan.work.application.AssignmentParticipationService(
            taskRepository,
            assignmentRepository,
            accountLinks,
            seasonFacts,
            failedAudit,
            transactions,
            java.time.Clock.systemUTC(),
            new com.seasonplan.work.adapter.out.persistence.JdbcParticipantQueries(jdbc));
    assertThatThrownBy(() -> service.confirm(fixture.taskId(), fixture.assignmentId(), actor))
        .isInstanceOf(IllegalStateException.class);
    assertThat(assignmentRepository.findByMagicTaskId(fixture.taskId()).get(0).status())
        .isEqualTo(com.seasonplan.work.domain.AssignmentStatus.PROPOSED);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from work_participation_confirmations where assignment_id = ?",
                Integer.class,
                fixture.assignmentId()))
        .isZero();
    assertThatThrownBy(
            () ->
                participation.confirm(
                    fixture.taskId(),
                    fixture.assignmentId(),
                    new com.seasonplan.identity.api.CurrentActor(
                        UUID.randomUUID(),
                        "other",
                        Set.of(com.seasonplan.identity.api.ActorRole.FAIRY_PARTICIPANT))))
        .isInstanceOf(com.seasonplan.identity.api.AccessDeniedForRoleException.class);
  }

  @Test
  void legacyConfirmedAssignmentCannotBeDeletedWithoutNewHistory() throws Exception {
    var fixture = proposedTask("legacy-confirmed-" + UUID.randomUUID());
    jdbc.update(
        "update fairy_assignments set status = 'CONFIRMED' where id = ?", fixture.assignmentId());
    assertThatThrownBy(
            () -> jdbc.update("delete from fairy_assignments where id = ?", fixture.assignmentId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThat(assignmentRepository.findByMagicTaskId(fixture.taskId()).get(0).confirmedAt())
        .isNull();
  }

  @Test
  void executionParticipantSnapshotCannotBeExtendedAfterCommandCommit() throws Exception {
    var fixture = proposedTask("late-snapshot-" + UUID.randomUUID());
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "coordinator",
            Set.of(com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR));
    var policy =
        new com.seasonplan.work.application.port.WorkExecutionPolicy() {
          public String version() {
            return "test-approved-v1";
          }

          public void require(
              com.seasonplan.identity.api.CurrentActor a,
              com.seasonplan.work.api.ExecutionRequest r) {}
        };
    var service =
        new com.seasonplan.work.application.WorkExecutionService(
            taskRepository,
            assignmentRepository,
            executionRepository,
            seasonFacts,
            audit,
            transactions,
            java.time.Clock.systemUTC(),
            policy);
    var fact =
        service.record(
            new com.seasonplan.work.api.ExecutionRequest(
                UUID.randomUUID(),
                fixture.taskId(),
                com.seasonplan.work.api.ExecutionKind.START,
                null),
            actor);
    jdbc.update(
        "update fairy_assignments set status = 'CONFIRMED' where id = ?", fixture.assignmentId());
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into work_execution_participants(operation_id, "
                        + "assignment_id, task_id, participant_id, role, talent, "
                        + "confirmed_at) select ?, id, magic_task_id, fairy_id, role, "
                        + "talent, confirmed_at from fairy_assignments where id = ?",
                    fact.request().operationId(),
                    fixture.assignmentId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThat(execution.history(fixture.taskId()).get(0).participants()).isEmpty();
  }

  @Autowired com.seasonplan.ritual.application.port.RitualStartRepository ritualStarts;
  @Autowired com.seasonplan.ritual.api.RitualCommands ritualCommands;

  @Test
  void ritualStartReceiptSurvivesCompletionAndCannotBeRewritten() {
    UUID id = plan();
    var session = ritual(id, 1);
    var request = new com.seasonplan.ritual.api.RitualCommands.Start(UUID.randomUUID(), id);
    long revision =
        jdbc.queryForObject(
            "select material_revision from season_plans where id = ?", Long.class, id);
    var receipt =
        new com.seasonplan.ritual.api.RitualCommands.Started(
            request,
            "starter",
            revision,
            "sanction-1",
            "approved-test-v1",
            com.seasonplan.ritual.api.RitualCommands.LaunchOutcome.STARTED,
            session);
    transactions.execute(
        id,
        () -> {
          rituals.save(session);
          ritualStarts.insert(receipt);
          return null;
        });
    rituals.save(session.fail("FAILED", "actual failure", TIME.plusSeconds(60)));
    assertThat(ritualStarts.find(request.operationId())).contains(receipt);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update ritual_start_operations set sanction_id = 'changed' "
                        + "where operation_id = ?",
                    request.operationId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "delete from ritual_start_operations where operation_id = ?",
                    request.operationId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    assertThatThrownBy(() -> jdbc.execute("truncate ritual_start_operations"))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "coordinator",
            Set.of(com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR));
    assertThatThrownBy(
            () ->
                ritualCommands.start(
                    new com.seasonplan.ritual.api.RitualCommands.Start(UUID.randomUUID(), id),
                    actor))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            failure ->
                assertThat(((DomainValidationException) failure).fieldErrors())
                    .containsEntry(
                        "sanction", List.of("current unused Chief Keeper sanction required")));
  }

  @Test
  void ritualProtocolKeepsTrustedActorAfterRestart() {
    UUID id = plan();
    jdbc.update("update season_plans set status = 'RITUAL_READY' where id = ?", id);
    var session = ritual(id, 1);
    rituals.save(session);
    var saved =
        ritualService.recordEvent(
            session.id(),
            "DIAGNOSTIC",
            "observed",
            com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR,
            "trusted-actor");
    assertThat(saved.events().get(0).actorId()).isEqualTo("trusted-actor");
    assertThat(rituals.find(session.id()).orElseThrow().events().get(0).actorId())
        .isEqualTo("trusted-actor");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update ritual_session_events set actor_id = 'forged' where session_id = ?",
                    session.id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Autowired
  com.seasonplan.monitoring.application.port.MeasurementEvidenceRepository measurementEvidence;

  @Autowired com.seasonplan.monitoring.api.MetricIngestion ingestion;

  @Test
  void territoryMeasurementReplayRetainsPinnedAssessmentAndAtomicCriticalEffects() {
    UUID id = plan();
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", id);
    jdbc.update(
        "insert into season_plan_target_territories(id, "
            + "season_plan_id, territory) values (gen_random_uuid(), ?, "
            + "'north')",
        id);
    var seasons = new com.seasonplan.season.application.SeasonQueryService(planRepository);
    com.seasonplan.monitoring.application.port.MetricAssessmentPolicy policy =
        new com.seasonplan.monitoring.application.port.MetricAssessmentPolicy() {
          public void requireAvailable() {}

          public Assessment evaluate(
              com.seasonplan.season.api.SeasonFacts plan,
              com.seasonplan.monitoring.api.MetricIngestion.Observation input,
              UUID metricId,
              Instant now,
              com.seasonplan.identity.api.CurrentActor actor) {
            var alert =
                new com.seasonplan.response.api.MetricReactions.AlertSpec(
                    "CRITICAL_METRIC", Set.of("owner"), "critical");
            return new Assessment(
                BigDecimal.TEN,
                BigDecimal.ONE,
                new BigDecimal("0.1"),
                true,
                true,
                "target-test-v1",
                "classification-test-v1",
                new com.seasonplan.response.api.MetricReactions.Reaction(
                    new com.seasonplan.response.api.MetricReactions.IncidentSpec(
                        com.seasonplan.response.api.MetricReactions.IncidentType.CLIMATE,
                        com.seasonplan.response.api.MetricReactions.Severity.CRITICAL,
                        "actual critical",
                        "consequence"),
                    new com.seasonplan.response.api.MetricReactions.CorrectionSpec(
                        metricId.toString(), "mitigate", "owner", now.plusSeconds(60)),
                    alert,
                    null));
          }
        };
    var reaction =
        new com.seasonplan.response.application.MetricReactionService(
            incidents,
            actions,
            lifecycle,
            transactions,
            outbox,
            audit,
            java.time.Clock.systemUTC());
    var service =
        new com.seasonplan.monitoring.application.MetricIngestionService(
            seasons,
            metrics,
            measurementEvidence,
            reaction,
            transactions,
            audit,
            java.time.Clock.systemUTC(),
            policy);
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "balancer",
            Set.of(com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER));
    var input =
        new com.seasonplan.monitoring.api.MetricIngestion.Observation(
            "north",
            "sensor",
            UUID.randomUUID().toString(),
            "sensor-v1",
            "temperature",
            "CELSIUS",
            BigDecimal.ONE,
            TIME);
    var fact = service.record(id, input, actor);
    assertThat(service.record(id, input, actor)).isEqualTo(fact);
    assertThat(metrics.byImportKey(input.source(), input.eventId()).orElseThrow().critical())
        .isTrue();
    assertThat(metrics.byImportKey(input.source(), input.eventId()).orElseThrow().deviationScore())
        .isEqualByComparingTo("0.1");
    assertThat(
            jdbc.queryForObject("select status from season_plans where id = ?", String.class, id))
        .isEqualTo("ACTIVE");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "delete from measurement_evidence where metric_id = ?", fact.metric().id()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
    jdbc.update("update season_plans set status='ACTIVE' where id=?", id);
    int before = metrics.forPlan(id).size();
    int incidentCount = incidents.forPlan(id).size();
    var next =
        new com.seasonplan.monitoring.api.MetricIngestion.Observation(
            "north",
            "sensor",
            UUID.randomUUID().toString(),
            "sensor-v1",
            "temperature",
            "CELSIUS",
            BigDecimal.ONE,
            TIME);
    var invalid =
        new com.seasonplan.monitoring.api.MetricIngestion.Observation(
            "south",
            "sensor",
            UUID.randomUUID().toString(),
            "sensor-v1",
            "temperature",
            "CELSIUS",
            BigDecimal.ONE,
            TIME);
    assertThatThrownBy(
            () ->
                service.importMetrics(
                    id,
                    new com.seasonplan.monitoring.api.MetricIngestion.Batch(List.of(next, invalid)),
                    actor))
        .isInstanceOf(RuntimeException.class);
    assertThat(metrics.forPlan(id)).hasSize(before);
    assertThat(incidents.forPlan(id)).hasSize(incidentCount);
    assertThat(jdbc.queryForObject("select status from season_plans where id=?", String.class, id))
        .isEqualTo("ACTIVE");

    assertThatThrownBy(
            () ->
                service.record(
                    id,
                    new com.seasonplan.monitoring.api.MetricIngestion.Observation(
                        "south",
                        input.source(),
                        input.eventId(),
                        "sensor-v1",
                        "temperature",
                        "CELSIUS",
                        BigDecimal.ONE,
                        TIME),
                    actor))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void approvedMetricCorrectionIsAtomicIdempotentAndCannotDowngradeEmergency() {
    UUID id = plan();
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", id);
    jdbc.update(
        "insert into season_plan_target_territories(id, "
            + "season_plan_id, territory) values (gen_random_uuid(), ?, "
            + "'north')",
        id);
    var seasons = new com.seasonplan.season.application.SeasonQueryService(planRepository);
    String foreignKey = UUID.randomUUID().toString();
    actions.save(
        CorrectionAction.open(
            UUID.randomUUID(),
            plan(),
            null,
            foreignKey,
            "another season's work",
            "owner",
            TIME.plusSeconds(600)));
    var policy =
        new com.seasonplan.monitoring.application.port.MetricAssessmentPolicy() {
          public void requireAvailable() {}

          public Assessment evaluate(
              com.seasonplan.season.api.SeasonFacts plan,
              com.seasonplan.monitoring.api.MetricIngestion.Observation input,
              UUID metricId,
              Instant now,
              com.seasonplan.identity.api.CurrentActor actor) {
            var severity =
                input.sourceVersion().equals("critical")
                    ? com.seasonplan.response.api.MetricReactions.Severity.CRITICAL
                    : com.seasonplan.response.api.MetricReactions.Severity.MEDIUM;
            var incident =
                new com.seasonplan.response.api.MetricReactions.IncidentSpec(
                    com.seasonplan.response.api.MetricReactions.IncidentType.CLIMATE,
                    severity,
                    "observed deviation",
                    "actual impact");
            String correctionKey =
                input.sourceVersion().equals("foreign") ? foreignKey : metricId.toString();
            var correction =
                new com.seasonplan.response.api.MetricReactions.CorrectionSpec(
                    correctionKey,
                    "test mitigation",
                    actor.userId().toString(),
                    now.plusSeconds(600));
            var alert =
                new com.seasonplan.response.api.MetricReactions.AlertSpec(
                    "METRIC_INCIDENT", Set.of(actor.userId().toString()), "test alert");
            var reaction =
                new com.seasonplan.response.api.MetricReactions.Reaction(
                    incident, correction, alert, null);
            boolean critical =
                severity == com.seasonplan.response.api.MetricReactions.Severity.CRITICAL;
            boolean enterCorrection = !input.sourceVersion().equals("no-directive");
            return new Assessment(
                BigDecimal.TEN,
                BigDecimal.ONE,
                BigDecimal.ZERO,
                true,
                critical,
                "test-target-v2",
                "test-metric-assessment-v2",
                reaction,
                enterCorrection);
          }
        };
    var reactions =
        new com.seasonplan.response.application.MetricReactionService(
            incidents,
            actions,
            lifecycle,
            transactions,
            outbox,
            audit,
            java.time.Clock.systemUTC());
    var service =
        new com.seasonplan.monitoring.application.MetricIngestionService(
            seasons,
            metrics,
            measurementEvidence,
            reactions,
            transactions,
            audit,
            java.time.Clock.systemUTC(),
            policy);
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "test-balancer",
            Set.of(com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER));
    java.util.function.BiFunction<
            String, String, com.seasonplan.monitoring.api.MetricIngestion.Observation>
        observe =
            (territory, version) ->
                new com.seasonplan.monitoring.api.MetricIngestion.Observation(
                    territory,
                    "test-balancer",
                    UUID.randomUUID().toString(),
                    version,
                    "temperature",
                    "CELSIUS",
                    BigDecimal.TEN,
                    TIME);
    var correctionInput = observe.apply("north", "enter-correction");
    var invalidTerritory = observe.apply("south", "enter-correction");
    assertThatThrownBy(
            () ->
                service.importMetrics(
                    id,
                    new com.seasonplan.monitoring.api.MetricIngestion.Batch(
                        List.of(correctionInput, invalidTerritory)),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(() -> service.record(id, observe.apply("north", "foreign"), actor))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    assertThat(metrics.forPlan(id)).isEmpty();
    assertThat(incidents.forPlan(id)).isEmpty();
    assertThat(actions.forPlan(id)).isEmpty();
    assertThat(audit.entriesFor(id)).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id = ?",
                Long.class,
                id))
        .isZero();

    service.record(id, observe.apply("north", "no-directive"), actor);
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    var recorded = service.record(id, correctionInput, actor);
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    assertThat(service.record(id, correctionInput, actor))
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(recorded);
    assertThat(metrics.forPlan(id)).hasSize(2);
    assertThat(incidents.forPlan(id)).hasSize(2);
    assertThat(actions.forPlan(id))
        .hasSize(2)
        .allSatisfy(a -> assertThat(a.incidentId()).isNotNull());
    assertThat(audit.entriesFor(id))
        .filteredOn(e -> e.action() == AuditAction.SEASON_OPERATIONAL_DECISION)
        .isEmpty();
    service.record(id, observe.apply("north", "enter-correction"), actor);
    service.record(id, observe.apply("north", "critical"), actor);
    service.record(id, observe.apply("north", "enter-correction"), actor);
    assertThat(seasons.get(id).status())
        .isEqualTo(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    assertThat(audit.entriesFor(id))
        .filteredOn(e -> e.action() == AuditAction.SEASON_OPERATIONAL_DECISION)
        .hasSize(1);
    assertThat(audit.entriesFor(id))
        .filteredOn(e -> e.action() == AuditAction.SEASON_EMERGENCY_ENTERED)
        .isEmpty();
    jdbc.update("update season_plans set status = 'COMPLETED' where id = ?", id);
    assertThatThrownBy(() -> service.record(id, observe.apply("north", "enter-correction"), actor))
        .isInstanceOf(DomainValidationException.class);
    assertThat(metrics.forPlan(id)).hasSize(5);
  }

  @Autowired com.seasonplan.response.application.port.ResponseHistoryRepository responseHistory;
  @Autowired com.seasonplan.response.api.ResponseCommands responseCommands;

  @Test
  void manualResponseHistoryReplaysAndKeepsOriginalOpeningDetails() {
    UUID id = plan();
    jdbc.update("update season_plans set status='ACTIVE' where id=?", id);
    var seasons = new com.seasonplan.season.application.SeasonQueryService(planRepository);
    var queries = new com.seasonplan.response.application.ResponseQueryService(incidents, actions);
    com.seasonplan.response.application.port.ResponseOperationPolicy policy =
        new com.seasonplan.response.application.port.ResponseOperationPolicy() {
          public void requireAvailable() {}

          public Decision evaluate(
              com.seasonplan.response.api.ResponseCommands.Command command,
              com.seasonplan.season.api.SeasonFacts plan,
              List<MagicIncident> incidents,
              List<CorrectionAction> actions,
              com.seasonplan.identity.api.CurrentActor actor) {
            return new Decision("approved-response-test-v1", MagicIncident.Severity.CRITICAL);
          }
        };
    var service =
        new com.seasonplan.response.application.ResponseCommandService(
            incidentService,
            seasons,
            queries,
            responseHistory,
            transactions,
            policy,
            java.time.Clock.systemUTC());
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "controller",
            Set.of(com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN));
    var request =
        new com.seasonplan.response.api.ResponseCommands.Command(
            UUID.randomUUID(),
            id,
            com.seasonplan.response.api.ResponseCommands.Kind.REGISTER,
            null,
            null,
            MagicIncident.Type.CLIMATE,
            null,
            "original cause",
            "original consequence",
            null,
            null,
            null,
            null,
            null);
    var registered = service.execute(request, actor);
    assertThat(service.execute(request, actor)).isEqualTo(registered);
    assertThat(jdbc.queryForObject("select status from season_plans where id=?", String.class, id))
        .isEqualTo("ACTIVE");
    var update =
        new com.seasonplan.response.api.ResponseCommands.Command(
            UUID.randomUUID(),
            id,
            com.seasonplan.response.api.ResponseCommands.Kind.UPDATE_DETAILS,
            registered.incident().id(),
            null,
            null,
            null,
            "investigated cause",
            "investigated consequence",
            null,
            null,
            null,
            null,
            null);
    service.execute(update, actor);
    assertThat(service.incidents(id).get(0).cause()).isEqualTo("investigated cause");
    assertThat(queries.incidentsForPlan(id))
        .singleElement()
        .satisfies(
            current -> {
              assertThat(current.cause()).isEqualTo("investigated cause");
              assertThat(current.consequences()).isEqualTo("investigated consequence");
            });
    assertThat(incidents.find(registered.incident().id()).orElseThrow().cause())
        .isEqualTo("original cause");
    assertThat(responseHistory.history(id)).hasSize(2);
    var create =
        new com.seasonplan.response.api.ResponseCommands.Command(
            UUID.randomUUID(),
            id,
            com.seasonplan.response.api.ResponseCommands.Kind.CREATE_CORRECTION,
            registered.incident().id(),
            null,
            null,
            null,
            null,
            null,
            "actual mitigation",
            actor.userId().toString(),
            TIME.plusSeconds(3600),
            null,
            null);
    var action = service.execute(create, actor).correction();
    var resolve =
        new com.seasonplan.response.api.ResponseCommands.Command(
            UUID.randomUUID(),
            id,
            com.seasonplan.response.api.ResponseCommands.Kind.RESOLVE,
            registered.incident().id(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "mitigation checked");
    assertThatThrownBy(() -> service.execute(resolve, actor))
        .isInstanceOf(DomainValidationException.class);
    for (var status : List.of(CorrectionAction.Status.IN_PROGRESS, CorrectionAction.Status.DONE)) {
      service.execute(
          new com.seasonplan.response.api.ResponseCommands.Command(
              UUID.randomUUID(),
              id,
              com.seasonplan.response.api.ResponseCommands.Kind.PROGRESS,
              null,
              action.id(),
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              status,
              "actual progress"),
          actor);
    }
    assertThat(service.execute(resolve, actor).incident().status())
        .isEqualTo(MagicIncident.Status.RESOLVED);
    var reopen =
        new com.seasonplan.response.api.ResponseCommands.Command(
            UUID.randomUUID(),
            id,
            com.seasonplan.response.api.ResponseCommands.Kind.REOPEN,
            registered.incident().id(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            "new evidence");
    assertThat(service.execute(reopen, actor).incident().status())
        .isEqualTo(MagicIncident.Status.OPEN);
    assertThat(service.incidents(id).get(0).cause()).isEqualTo("investigated cause");
    assertThat(jdbc.queryForObject("select status from season_plans where id=?", String.class, id))
        .isEqualTo("ACTIVE");
    assertThatThrownBy(
            () ->
                service.execute(
                    new com.seasonplan.response.api.ResponseCommands.Command(
                        request.operationId(),
                        id,
                        com.seasonplan.response.api.ResponseCommands.Kind.REGISTER,
                        null,
                        null,
                        MagicIncident.Type.CLIMATE,
                        null,
                        "changed",
                        "changed",
                        null,
                        null,
                        null,
                        null,
                        null),
                    actor))
        .isInstanceOf(DomainValidationException.class);

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "delete from response_command_history where operation_id=?",
                    request.operationId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Test
  void ritualReceiptCannotBeAttachedAfterSessionTransaction() {
    UUID id = plan();
    var session = ritual(id, 1);
    rituals.save(session);
    long revision =
        jdbc.queryForObject(
            "select material_revision from season_plans where id=?", Long.class, id);
    var receipt =
        new com.seasonplan.ritual.api.RitualCommands.Started(
            new com.seasonplan.ritual.api.RitualCommands.Start(UUID.randomUUID(), id),
            "starter",
            revision,
            "sanction",
            "approved-test-v1",
            com.seasonplan.ritual.api.RitualCommands.LaunchOutcome.STARTED,
            session);
    assertThatThrownBy(
            () ->
                transactions.execute(
                    id,
                    () -> {
                      ritualStarts.insert(receipt);
                      return null;
                    }))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Test
  void ritualFacadeUsesRealTransactionsAndKeepsOriginalReceiptAfterProtocolAndFailure() {
    var draft =
        seasonPlans.createDraft(
            com.seasonplan.lifecycle.service.SeasonPlanTestFixture.validPlanDraft("planner"),
            com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER,
            "planner");
    UUID id = draft.id();
    seasonPlans.submitForApproval(
        id, com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER, "planner");
    var reserve =
        pollenService.requestReservation(
            id, 10, com.seasonplan.identity.api.ActorRole.POLLEN_GUARDIAN, "pollen");
    pollenService.confirmReservation(
        reserve.id(),
        10,
        "approved",
        com.seasonplan.identity.api.ActorRole.POLLEN_GUARDIAN,
        "pollen");
    seasonPlans.verify(id, com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN, "chief");
    seasonPlans.approve(
        id, "approved", com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN, "chief");
    jdbc.update("update season_plans set status='RITUAL_READY' where id=?", id);
    var seasons = new com.seasonplan.season.application.SeasonQueryService(planRepository);
    com.seasonplan.ritual.api.RitualReadinessChecker checker =
        plan ->
            new com.seasonplan.ritual.api.RitualReadinessChecker.Readiness(
                List.of(),
                List.of(new RitualSession.Participant("confirmed-fairy", "lead", TIME)),
                Set.of("LAUNCH"));
    var engine =
        new com.seasonplan.ritual.application.RitualService(
            seasons,
            lifecycle,
            rituals,
            new com.seasonplan.response.application.ResponseQueryService(incidents, actions),
            checker,
            transactions,
            audit,
            java.time.Clock.systemUTC());
    com.seasonplan.ritual.application.port.RitualAuthority authority =
        new com.seasonplan.ritual.application.port.RitualAuthority() {
          public void requireAvailable() {}

          public Sanction authorize(
              com.seasonplan.season.api.SeasonFacts plan,
              com.seasonplan.identity.api.CurrentActor actor) {
            return new Sanction(
                plan.materialRevision(), "approved-sanction-test", "launch-test-v1");
          }

          public String requireSuccessfulCompletion(
              com.seasonplan.season.api.SeasonFacts plan,
              RitualSession session,
              com.seasonplan.ritual.api.RitualCommands.Started receipt,
              com.seasonplan.identity.api.CurrentActor actor) {
            return "completion-test-v1";
          }
        };
    var service =
        new com.seasonplan.ritual.application.RitualCommandService(
            engine, ritualStarts, seasons, transactions, authority, approvals);
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            UUID.randomUUID(),
            "coordinator",
            Set.of(com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR));
    var request = new com.seasonplan.ritual.api.RitualCommands.Start(UUID.randomUUID(), id);
    assertThatThrownBy(() -> service.start(request, actor))
        .isInstanceOf(DomainValidationException.class);
    UUID chiefId = UUID.randomUUID();
    jdbc.update(
        "insert into users(id, username, display_name) values (?, ?, 'Chief')",
        chiefId,
        chiefId.toString());
    jdbc.update("insert into user_roles(user_id, role) values (?, 'CHIEF_GUARDIAN')", chiefId);
    var chief =
        new com.seasonplan.identity.api.CurrentActor(
            chiefId, "chief", Set.of(com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN));
    var sanction = approvals.sanction(id, draft.materialRevision(), UUID.randomUUID(), chief);
    var receipt = service.start(request, actor);
    assertThat(service.start(request, actor)).isEqualTo(receipt);
    assertThat(
            jdbc.queryForObject(
                "select chief_sanction_id from ritual_start_operations where operation_id=?",
                UUID.class,
                request.operationId()))
        .isEqualTo(sanction.id());
    service.event(
        new com.seasonplan.ritual.api.RitualCommands.ProtocolEvent(
            receipt.session().id(), "DIAGNOSTIC", "actual observation"),
        actor);
    var failed =
        service.finish(
            new com.seasonplan.ritual.api.RitualCommands.Finish(
                receipt.session().id(), "FAILED", "actual failure"),
            actor);
    assertThat(failed.result()).isEqualTo(RitualSession.Result.FAILED);
    assertThat(service.start(request, actor)).isEqualTo(receipt);
    assertThat(receipt.session().events()).isEmpty();
    assertThatThrownBy(
            () ->
                service.start(
                    new com.seasonplan.ritual.api.RitualCommands.Start(UUID.randomUUID(), id),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    assertThat(approvals.sanction(id, draft.materialRevision(), sanction.id(), chief))
        .isEqualTo(sanction);
    assertThat(rituals.find(receipt.session().id()).orElseThrow().events().get(0).actorId())
        .isEqualTo(actor.userId().toString());
    assertThatThrownBy(
            () ->
                service.start(
                    new com.seasonplan.ritual.api.RitualCommands.Start(request.operationId(), id),
                    new com.seasonplan.identity.api.CurrentActor(
                        UUID.randomUUID(), "other", actor.roles())))
        .isInstanceOf(DomainValidationException.class);
  }

  @Autowired com.seasonplan.pollen.application.PollenService pollenService;
  @Autowired com.seasonplan.season.api.SeasonApprovalEvidence approvals;

  private UUID plan() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "insert into season_plans(id, season_type, status, "
            + "natural_phenomenon_parameters, target_climate_metrics, "
            + "created_by, updated_by) values (?, 'SPRING', 'DRAFT', "
            + "'{}'::jsonb, '{}'::jsonb, 'test', 'test')",
        id);
    return id;
  }

  private ClimateMetric metric(UUID plan, String key, String value) {
    return new ClimateMetric(
        UUID.randomUUID(),
        plan,
        "sensor",
        key,
        MetricDefinition.TEMPERATURE,
        new BigDecimal(value),
        new BigDecimal("20.0"),
        new BigDecimal("2.00"),
        null,
        TIME);
  }

  private RitualSession ritual(UUID plan, int attempt) {
    return RitualSession.start(
        UUID.randomUUID(),
        plan,
        attempt,
        "starter",
        TIME,
        List.of(new RitualSession.Participant("fairy", "RITUAL_LEAD", TIME)));
  }

  private MagicIncident incident(UUID plan) {
    return new MagicIncident(
        UUID.randomUUID(),
        plan,
        MagicIncident.Type.CLIMATE,
        MagicIncident.Severity.CRITICAL,
        MagicIncident.Status.OPEN,
        "cause",
        "consequences",
        "actor",
        TIME);
  }

  @Autowired com.seasonplan.work.api.WorkQueries workQueries;
  @Autowired com.seasonplan.response.api.ResponseQueries responseQueries;
  @Autowired com.seasonplan.ritual.api.RitualQueries ritualQueries;
  @Autowired com.seasonplan.monitoring.api.MetricQueries metricQueries;
  @Autowired com.seasonplan.work.application.port.MagicTaskRepository taskRepository;
  @Autowired com.seasonplan.work.application.port.FairyAssignmentRepository assignmentRepository;

  @Test
  void publicOwnerQueriesRoundTripCurrentStateWithoutChangingEarlierSnapshots() {
    UUID id = plan();
    var window =
        new com.seasonplan.shared.domain.TimeWindow(
            java.time.LocalDateTime.of(2026, 1, 1, 10, 0),
            java.time.LocalDateTime.of(2026, 1, 1, 11, 0));
    var task =
        new com.seasonplan.work.domain.MagicTask(
            "task",
            "description",
            "talent",
            window,
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WEATHER");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(id);
    taskRepository.save(task, "actor");
    var assignment =
        new com.seasonplan.work.domain.FairyAssignment(
            UUID.randomUUID(),
            task.id(),
            "fairy",
            "LEAD",
            "talent",
            com.seasonplan.work.domain.AssignmentStatus.CONFIRMED,
            TIME);
    assignmentRepository.save(assignment, "actor");
    var observed = metric(id, UUID.randomUUID().toString(), "24");
    metrics.save(observed);
    var incident = incident(id);
    incidents.save(incident);
    var action =
        CorrectionAction.open(
            UUID.randomUUID(),
            id,
            incident.id(),
            UUID.randomUUID().toString(),
            "correct",
            "owner",
            com.seasonplan.shared.domain.ExecutionTime.canonical(TIME));
    actions.save(action);
    var session = ritual(id, 1);
    rituals.save(session);
    final var taskFacts = workQueries.tasksForPlan(id);
    var assignmentFacts = workQueries.assignmentsForTask(task.id());
    final var incidentFacts = responseQueries.incidentsForPlan(id);
    final var ritualFacts = ritualQueries.forPlan(id);
    assertThat(metricQueries.forPlan(id)).containsExactly(observed);
    assertThat(responseQueries.correctionsForPlan(id)).containsExactly(action);
    assertThat(assignmentFacts.get(0).confirmedAt())
        .isEqualTo(com.seasonplan.shared.domain.ExecutionTime.canonical(TIME));
    task.updateFrom(
        new com.seasonplan.work.domain.MagicTask(
            "updated",
            "description",
            "talent",
            window,
            com.seasonplan.work.domain.MagicTaskStatus.TODO,
            "WEATHER"));
    taskRepository.save(task, "actor");
    incidents.save(incident.resolve());
    rituals.save(session.addEvent(new RitualSession.Event(TIME.plusSeconds(1), "LAUNCH", "ok")));
    assertThat(taskFacts.get(0).title()).isEqualTo("task");
    assertThat(workQueries.tasksForPlan(id).get(0).title()).isEqualTo("updated");
    assertThat(incidentFacts.get(0).critical()).isTrue();
    assertThat(responseQueries.incidentsForPlan(id).get(0).critical()).isFalse();
    assertThat(ritualFacts.get(0).events()).isEmpty();
    assertThat(ritualQueries.forPlan(id).get(0).events()).hasSize(1);
    assertThatThrownBy(taskFacts::clear).isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(assignmentFacts::clear).isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void runtimeCompositionUsesRealRepositoriesAndProviders() {
    assertThat(metrics).isInstanceOf(JdbcClimateMetricRepository.class);
    assertThat(actions).isInstanceOf(JdbcCorrectionActionRepository.class);
    assertThat(incidents).isInstanceOf(JdbcMagicIncidentRepository.class);
    assertThat(rituals).isInstanceOf(JdbcRitualSessionRepository.class);
    assertThat(readiness)
        .isInstanceOf(com.seasonplan.workflows.application.ComputedRitualReadinessChecker.class);
    assertThat(org.springframework.test.util.ReflectionTestUtils.getField(monitoring, "metrics"))
        .isSameAs(metrics);
    assertThat(org.springframework.test.util.ReflectionTestUtils.getField(monitoring, "rules"))
        .isInstanceOf(com.seasonplan.monitoring.application.PinnedMetricRuleProvider.class);
    assertThat(
            org.springframework.test.util.ReflectionTestUtils.getField(ritualService, "readiness"))
        .isSameAs(readiness);
    assertThat(
            org.springframework.test.util.ReflectionTestUtils.getField(
                incidentService, "incidents"))
        .isSameAs(incidents);
  }

  @Test
  void roundTripsAndExactReplaysAndRejectsConflicts() {
    UUID plan = plan();
    String key = UUID.randomUUID().toString();
    ClimateMetric metric = metric(plan, key, "23.0000000001");
    metrics.save(metric);
    ClimateMetric read = metrics.byImportKey("sensor", key).orElseThrow();
    assertThat(read.value()).isEqualByComparingTo("23.0000000001");
    assertThat(read.observedAt()).isEqualTo(Instant.parse("2026-01-02T03:04:05.123456Z"));
    metrics.save(metric(plan, key, "23.00000000010"));
    assertThatThrownBy(() -> metrics.save(metric(plan, key, "23.1")))
        .hasRootCauseInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update climate_metrics set metric_value = 5 where id = ?", metric.id()))
        .isInstanceOf(RuntimeException.class);
    MagicIncident incident = incident(plan);
    incidents.save(incident);
    incidents.save(incident.resolve());
    assertThat(incidents.find(incident.id()).orElseThrow().status())
        .isEqualTo(MagicIncident.Status.RESOLVED);
    CorrectionAction action =
        CorrectionAction.open(
            UUID.randomUUID(), plan, incident.id(), key, "correct", "owner", TIME);
    actions.save(action);
    actions.save(action);
    CorrectionAction completed =
        action
            .transition(CorrectionAction.Status.IN_PROGRESS, null)
            .transition(CorrectionAction.Status.DONE, null);
    actions.save(action.transition(CorrectionAction.Status.IN_PROGRESS, null));
    actions.save(completed);
    actions.save(completed);
    assertThat(actions.find(action.id()).orElseThrow().status())
        .isEqualTo(CorrectionAction.Status.DONE);
    assertThatThrownBy(() -> actions.save(action))
        .hasRootCauseInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update correction_actions set description = 'changed' where id = ?",
                    action.id()))
        .isInstanceOf(RuntimeException.class);
    RitualSession started = ritual(plan, 1);
    rituals.save(started);
    RitualSession withEvent =
        started.addEvent(new RitualSession.Event(TIME.plusSeconds(1), "LAUNCH", "ok"));
    rituals.save(withEvent);
    RitualSession finished = withEvent.succeed(TIME.plusSeconds(2));
    rituals.save(finished);
    rituals.save(finished);
    RitualSession readRitual = rituals.find(started.id()).orElseThrow();
    assertThat(readRitual.participants()).hasSize(1);
    assertThat(readRitual.events()).hasSize(1);
    assertThat(readRitual.result()).isEqualTo(RitualSession.Result.SUCCESS);
    assertThatThrownBy(() -> rituals.save(ritual(plan, 2))).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update ritual_session_events set payload = 'changed' where session_id = ?",
                    started.id()))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into ritual_session_participants values (?, 3, 'fake', 'fake', now())",
                    started.id()))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void failedRitualCanRetryButAttemptNumberCannotBeReused() {
    UUID plan = plan();
    RitualSession first = ritual(plan, 1);
    rituals.save(first);
    rituals.save(first.fail("FAIL", "failed", TIME.plusSeconds(2)));
    assertThatThrownBy(() -> rituals.save(ritual(plan, 1))).isInstanceOf(RuntimeException.class);
    RitualSession second = ritual(plan, 2);
    rituals.save(second);
    assertThat(rituals.forPlan(plan)).extracting(RitualSession::attempt).containsExactly(1, 2);
    rituals.save(second.succeed(TIME.plusSeconds(3)));
    rituals.save(first.fail("FAIL", "failed", TIME.plusSeconds(2)));
    assertThat(rituals.find(first.id()).orElseThrow().result())
        .isEqualTo(RitualSession.Result.FAILED);
  }

  @Test
  void databaseRejectsCrossPlanIncidentAndIncompleteCanonicalRows() {
    UUID first = plan();
    UUID second = plan();
    MagicIncident incident = incident(first);
    incidents.save(incident);
    CorrectionAction wrong =
        CorrectionAction.open(
            UUID.randomUUID(),
            second,
            incident.id(),
            UUID.randomUUID().toString(),
            "bad",
            "owner",
            TIME);
    assertThatThrownBy(() -> actions.save(wrong)).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into climate_metrics(id, season_plan_id, metric_key, "
                        + "metric_value, unit, source, measured_at, canonical) values "
                        + "(?, ?, 'temperature', 1, 'CELSIUS', 'sensor', now(), true)",
                    UUID.randomUUID(),
                    first))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void legacyRowsRemainPresentAndBlockAffectedOperations() throws Exception {
    UUID plan = plan();
    UUID id = UUID.randomUUID();
    jdbc.update(
        "update season_plans set execution_rules = cast(? as jsonb) where id = ?",
        mapper.writeValueAsString(configuredRules.snapshot()),
        plan);
    jdbc.execute("alter table magic_incidents disable trigger magic_incidents_require_canonical");
    try {
      jdbc.update(
          "insert into magic_incidents(id, season_plan_id, severity, "
              + "status, title, opened_by) values (?, ?, 'LOW', 'OPEN', "
              + "'historical', 'actor')",
          id,
          plan);
    } finally {
      jdbc.execute("alter table magic_incidents enable trigger magic_incidents_require_canonical");
    }
    try {
      assertThatThrownBy(() -> incidents.find(id))
          .hasRootCauseInstanceOf(IllegalStateException.class)
          .hasMessageContaining("operator remediation");
      assertThatThrownBy(() -> incidents.forPlan(plan))
          .hasRootCauseInstanceOf(IllegalStateException.class)
          .hasMessageContaining("operator remediation");
      assertThatThrownBy(() -> seasonPlans.calculateChecklist(plan))
          .isInstanceOfSatisfying(
              DomainValidationException.class,
              ex -> assertThat(ex.fieldErrors()).containsKey("executionRules"));
      assertThat(
              jdbc.queryForObject(
                  "select title from magic_incidents where id = ?", String.class, id))
          .isEqualTo("historical");
    } finally {
      jdbc.update("delete from magic_incidents where id = ?", id);
    }
  }

  @Test
  void jdbcBackedMonitoringReplayUsesCanonicalMicrosecondsWithoutDuplicateEffects()
      throws Exception {
    UUID plan = plan();
    jdbc.update(
        "update season_plans set status = 'ACTIVE', "
            + "target_climate_metrics = '{\"temperature\":20}'::jsonb, "
            + "execution_rules = cast(? as jsonb) where id = ?",
        mapper.writeValueAsString(configuredRules.snapshot()),
        plan);
    String key = UUID.randomUUID().toString();
    var input =
        new com.seasonplan.monitoring.application.MonitoringService.Measurement(
            "sensor", key, "temperature", "CELSIUS", new BigDecimal("20.00"), TIME);
    ClimateMetric first =
        monitoring.record(
            plan, input, com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER, "owner");
    ClimateMetric replay =
        monitoring.record(
            plan, input, com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER, "owner");
    assertThat(replay.id()).isEqualTo(first.id());
    assertThat(metrics.forPlan(plan)).hasSize(1);
    assertThat(audit.entriesFor(plan))
        .extracting(AuditLogEntry::action)
        .containsExactly(AuditAction.CLIMATE_METRIC_RECORDED);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id = ?",
                Integer.class,
                plan))
        .isZero();
  }

  @Test
  void creationTransactionRollsBackPlanAndAuditOnFailure() {
    UUID id = UUID.randomUUID();
    assertThatThrownBy(
            () ->
                transactions.create(
                    () -> {
                      jdbc.update(
                          "insert into season_plans(id, season_type, status, "
                              + "natural_phenomenon_parameters, target_climate_metrics, "
                              + "created_by, updated_by) values (?, 'SPRING', 'DRAFT', "
                              + "'{}'::jsonb, '{}'::jsonb, 'test', 'test')",
                          id);
                      audit.append(id, AuditAction.SEASON_PLAN_CREATED, "actor", null);
                      throw new IllegalStateException("after audit");
                    }))
        .hasMessage("after audit");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from season_plans where id = ?", Integer.class, id))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = ?",
                Integer.class,
                id))
        .isZero();
  }

  @Test
  void commandRollbackIncludesRepositoriesAuditAndOutbox() {
    UUID plan = plan();
    ClimateMetric metric = metric(plan, UUID.randomUUID().toString(), "20");
    String event = UUID.randomUUID().toString();
    assertThatThrownBy(
            () ->
                transactions.execute(
                    plan,
                    () -> {
                      metrics.save(metric);
                      audit.append(plan, AuditAction.SEASON_PLAN_CREATED, "actor", "rollback");
                      outbox.enqueue(
                          new NotificationOutbox.Event(
                              event,
                              plan,
                              "TEST",
                              Set.of("owner"),
                              Set.of(NotificationOutbox.Channel.IN_APP),
                              "message",
                              TIME));
                      throw new IllegalStateException("abort");
                    }))
        .hasMessage("abort");
    assertThat(metrics.forPlan(plan)).isEmpty();
    assertThat(audit.entriesFor(plan)).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where event_id = ?",
                Integer.class,
                event))
        .isZero();
  }

  @Autowired com.seasonplan.season.api.SeasonLifecycle lifecycle;
  @Autowired com.seasonplan.season.application.port.SeasonPlanRepository planRepository;

  @Test
  void nestedLifecycleCommandsRollBackStateAuditRitualAndOutboxWithOuterFailure() {
    for (String state : List.of("RITUAL_READY", "ACTIVE", "COMPLETED")) {
      UUID id = plan();
      jdbc.update("update season_plans set status = ? where id = ?", state, id);
      var session = ritual(id, 1).succeed(TIME);
      String event = UUID.randomUUID().toString();
      assertThatThrownBy(
              () ->
                  transactions.execute(
                      id,
                      () -> {
                        rituals.save(session);
                        var report =
                            new com.seasonplan.season.api.SeasonLifecycle.ReportEvidence(
                                UUID.randomUUID(), id, true, false);
                        if (state.equals("RITUAL_READY")) {
                          lifecycle.activate(
                              id,
                              new com.seasonplan.season.api.SeasonLifecycle.RitualEvidence(
                                  session.id(), id, true),
                              "actor");
                        } else if (state.equals("ACTIVE")) {
                          lifecycle.complete(id, report, "actor");
                        } else {
                          lifecycle.archive(id, report, "actor");
                        }
                        outbox.enqueue(
                            new NotificationOutbox.Event(
                                event,
                                id,
                                "TEST",
                                Set.of("owner"),
                                Set.of(NotificationOutbox.Channel.IN_APP),
                                "message",
                                TIME));
                        throw new IllegalStateException("outer failure");
                      }))
          .hasMessage("outer failure");
      assertThat(planRepository.findById(id).orElseThrow().status().name()).isEqualTo(state);
      assertThat(rituals.forPlan(id)).isEmpty();
      assertThat(audit.entriesFor(id)).isEmpty();
      assertThat(
              jdbc.queryForObject(
                  "select count(*) from notification_outbox where event_id = ?",
                  Integer.class,
                  event))
          .isZero();
    }
  }

  @Test
  void lifecycleAuditFailureRollsBackEveryTransition() {
    var failingAudit = org.mockito.Mockito.mock(com.seasonplan.audit.api.AuditTrail.class);
    org.mockito.Mockito.doAnswer(
            call -> {
              audit.append(
                  call.getArgument(0),
                  call.getArgument(1),
                  call.getArgument(2),
                  call.getArgument(3));
              throw new IllegalStateException("owner audit failed");
            })
        .when(failingAudit)
        .append(
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any());
    var owner =
        new com.seasonplan.season.application.SeasonLifecycleService(
            planRepository, transactions, failingAudit, java.time.Clock.systemUTC());
    for (String state : List.of("RITUAL_READY", "ACTIVE", "COMPLETED")) {
      UUID id = plan();
      jdbc.update("update season_plans set status = ? where id = ?", state, id);
      var report =
          new com.seasonplan.season.api.SeasonLifecycle.ReportEvidence(
              UUID.randomUUID(), id, true, false);
      assertThatThrownBy(
              () -> {
                if (state.equals("RITUAL_READY")) {
                  owner.activate(
                      id,
                      new com.seasonplan.season.api.SeasonLifecycle.RitualEvidence(
                          UUID.randomUUID(), id, true),
                      "actor");
                } else if (state.equals("ACTIVE")) {
                  owner.complete(id, report, "actor");
                } else {
                  owner.archive(id, report, "actor");
                }
              })
          .hasMessage("owner audit failed");
      assertThat(planRepository.findById(id).orElseThrow().status().name()).isEqualTo(state);
      assertThat(audit.entriesFor(id)).isEmpty();
    }
  }

  @Autowired com.seasonplan.response.api.MetricReactions metricReactions;

  @Test
  void responseOwnerReplayDeduplicatesPersistedIncidentCorrectionAuditAndNotification() {
    UUID id = plan();
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", id);
    var measurement = metric(id, UUID.randomUUID().toString(), "24");
    var spec =
        com.seasonplan.monitoring.domain.MetricReactionPolicy.evaluate(
            measurement, "v1", "owner", java.time.Duration.ofMinutes(5), TIME);
    var first = metricReactions.react(id, measurement.id(), spec, "balancer");
    var replay = metricReactions.react(id, measurement.id(), spec, "balancer");
    assertThat(replay).isEqualTo(first);
    assertThat(incidents.forPlan(id)).hasSize(1);
    assertThat(actions.forPlan(id)).hasSize(1);
    assertThat(actions.forPlan(id).get(0).incidentId()).isEqualTo(first.incidentId());
    assertThat(audit.entriesFor(id))
        .hasSize(3)
        .allMatch(entry -> entry.actorId().equals("balancer"));
    assertThat(planRepository.findById(id).orElseThrow().status().name()).isEqualTo("ACTIVE");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type = 'CRITICAL_METRIC'",
                Integer.class,
                id))
        .isEqualTo(1);
  }

  @Test
  void concurrentGlobalKeysAndRitualAttemptsHaveOnlyOneWinner() throws Exception {
    UUID first = plan();
    UUID second = plan();
    String metricKey = UUID.randomUUID().toString();
    assertThat(
            race(
                () -> metrics.save(metric(first, metricKey, "21")),
                () -> metrics.save(metric(second, metricKey, "22"))))
        .isEqualTo(1);
    String actionKey = UUID.randomUUID().toString();
    assertThat(
            race(
                () ->
                    actions.save(
                        CorrectionAction.open(
                            UUID.randomUUID(), first, null, actionKey, "a", "owner", TIME)),
                () ->
                    actions.save(
                        CorrectionAction.open(
                            UUID.randomUUID(), second, null, actionKey, "b", "owner", TIME))))
        .isEqualTo(1);
    assertThat(race(() -> rituals.save(ritual(first, 1)), () -> rituals.save(ritual(first, 2))))
        .isEqualTo(1);
  }

  private int race(Runnable a, Runnable b) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    try {
      Callable<Boolean> first =
          () -> {
            start.await();
            try {
              a.run();
              return true;
            } catch (RuntimeException ex) {
              return false;
            }
          };
      Callable<Boolean> second =
          () -> {
            start.await();
            try {
              b.run();
              return true;
            } catch (RuntimeException ex) {
              return false;
            }
          };
      Future<Boolean> x = pool.submit(first);
      Future<Boolean> y = pool.submit(second);
      start.countDown();
      return (x.get(15, TimeUnit.SECONDS) ? 1 : 0) + (y.get(15, TimeUnit.SECONDS) ? 1 : 0);
    } finally {
      pool.shutdownNow();
    }
  }
}
