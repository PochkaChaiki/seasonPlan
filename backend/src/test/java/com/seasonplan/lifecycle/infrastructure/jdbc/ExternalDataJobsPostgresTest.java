package com.seasonplan.lifecycle.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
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
@ActiveProfiles("test")
@org.springframework.test.annotation.DirtiesContext(
    classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@Testcontainers
class ExternalDataJobsPostgresTest {
  @Container
  static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:14");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", postgres::getJdbcUrl);
    r.add("spring.datasource.username", postgres::getUsername);
    r.add("spring.datasource.password", postgres::getPassword);
    r.add("spring.liquibase.user", postgres::getUsername);
    r.add("spring.liquibase.password", postgres::getPassword);
  }

  @org.junit.jupiter.api.AfterAll
  static void close(org.springframework.context.ConfigurableApplicationContext context) {
    new org.springframework.test.context.TestContextManager(ExternalDataJobsPostgresTest.class)
        .getTestContext()
        .markApplicationContextDirty(
            org.springframework.test.annotation.DirtiesContext.HierarchyMode.EXHAUSTIVE);
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired CommandTransaction tx;
  @Autowired SeasonQueries seasons;
  @Autowired AuditTrail audit;
  @Autowired NotificationOutbox outbox;
  @Autowired com.seasonplan.work.application.port.MagicTaskRepository tasks;
  @Autowired com.seasonplan.audit.api.AuditQueries auditQueries;
  @Autowired com.seasonplan.notification.api.NotificationInboxQueries inbox;
  @Autowired com.seasonplan.notification.api.NotificationRecipientDirectory directory;
  @Autowired com.seasonplan.notification.api.NotificationDeliveryGateway gateway;
  @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;
  @Autowired org.springframework.transaction.PlatformTransactionManager manager;
  @Autowired com.seasonplan.response.application.port.CorrectionActionRepository actions;
  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

  private UUID plan() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "insert into "
            + "season_plans(id,season_type,status,"
            + "natural_phenomenon_parameters,target_climate_metrics,"
            + "created_by,updated_by) values "
            + "(?,'SPRING','ACTIVE','{}'::jsonb,'{}'::jsonb,'test','test')",
        id);
    return id;
  }

  @Test
  void correctionEscalationRetriesAtomicallyAndRestartDoesNotRepeatNotice() {
    UUID plan = plan();
    UUID id = UUID.randomUUID();
    actions.save(
        com.seasonplan.response.domain.CorrectionAction.open(
            id, plan, null, "test:" + id, "Actual correction", "owner", NOW.minusSeconds(1)));
    var jobs =
        new com.seasonplan.response.adapter.out.persistence.JdbcCorrectionEscalationJobs(jdbc);
    jobs.seed(NOW);
    var claim = jobs.claim(NOW).orElseThrow();
    assertThat(jobs.claim(NOW)).isEmpty();
    var recovered = jobs.claim(NOW.plusSeconds(121)).orElseThrow();
    assertThat(recovered.token()).isNotEqualTo(claim.token());
    assertThatThrownBy(() -> jobs.complete(claim, NOW, true, "stale", NOW.plusSeconds(121)))
        .isInstanceOf(IllegalStateException.class);
    jobs.fail(recovered, NOW);
    var policy =
        new com.seasonplan.response.application.port.CorrectionEscalationPolicy() {
          public String version() {
            return "test-escalation-v1";
          }

          public Decision evaluate(
              com.seasonplan.response.domain.CorrectionAction a, SeasonFacts s, Instant now) {
            return new Decision(
                "system:test-escalator",
                "one",
                Set.of("owner"),
                "Overdue",
                now.plusSeconds(60),
                false);
          }
        };
    var broken = mock(AuditTrail.class);
    when(broken.appendForObject(any(), anyString(), any(), anyString(), anyString()))
        .thenThrow(new IllegalStateException("audit unavailable"));
    new com.seasonplan.response.application.CorrectionEscalationService(
            jobs,
            actions,
            seasons,
            tx,
            outbox,
            broken,
            policy,
            Clock.fixed(NOW.plusSeconds(400), ZoneOffset.UTC))
        .runOne();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id=?",
                Integer.class,
                plan))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from correction_escalation_receipts", Integer.class))
        .isZero();
    new com.seasonplan.response.application.CorrectionEscalationService(
            new com.seasonplan.response.adapter.out.persistence.JdbcCorrectionEscalationJobs(jdbc),
            actions,
            seasons,
            tx,
            outbox,
            audit,
            policy,
            Clock.fixed(NOW.plusSeconds(1000), ZoneOffset.UTC))
        .runOne();
    new com.seasonplan.response.application.CorrectionEscalationService(
            jobs,
            actions,
            seasons,
            tx,
            outbox,
            audit,
            policy,
            Clock.fixed(NOW.plusSeconds(1100), ZoneOffset.UTC))
        .runOne();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id=?",
                Integer.class,
                plan))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForList("select receipt from correction_escalation_receipts", String.class))
        .allSatisfy(
            text ->
                assertThat(text)
                    .contains("Actual correction")
                    .contains(NOW.minusSeconds(1).toString())
                    .contains("status=OPEN"));
    var current =
        actions
            .find(id)
            .orElseThrow()
            .transition(com.seasonplan.response.domain.CorrectionAction.Status.IN_PROGRESS, null);
    actions.save(current);
    actions.save(
        current.transition(com.seasonplan.response.domain.CorrectionAction.Status.DONE, null));
    new com.seasonplan.response.application.CorrectionEscalationService(
            jobs,
            actions,
            seasons,
            tx,
            outbox,
            audit,
            new com.seasonplan.response.application.UnavailableCorrectionEscalationPolicy(),
            Clock.fixed(NOW.plusSeconds(1200), ZoneOffset.UTC))
        .runOne();
    assertThat(jobs.claim(NOW.plusSeconds(2000))).isEmpty();
    assertThatThrownBy(() -> jdbc.update("delete from correction_escalation_receipts"))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Test
  void taskDeadlineUsesPolicyAndStopsAfterLegacyCompletion() {
    UUID plan = plan();
    var task =
        new com.seasonplan.work.domain.MagicTask(
            "Task",
            "Details",
            "water",
            new com.seasonplan.shared.domain.TimeWindow(
                java.time.LocalDateTime.of(2026, 1, 1, 0, 0),
                java.time.LocalDateTime.of(2026, 1, 2, 0, 0)),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WATER");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(plan);
    tasks.save(task, "test");
    var jobs = new com.seasonplan.work.adapter.out.persistence.JdbcTaskDeadlineJobs(jdbc);
    jobs.seed(NOW);
    UUID user = UUID.randomUUID();
    jdbc.update(
        "insert into users (id, username, display_name) values (?,?,'Deadline Test')",
        user,
        user.toString());
    jdbc.update("insert into user_roles(user_id, role) values (?, 'TALENT_COORDINATOR')", user);
    var policy =
        new com.seasonplan.work.application.port.TaskDeadlinePolicy() {
          public String version() {
            return "test-deadline-v1";
          }

          public Decision evaluate(
              com.seasonplan.work.api.TaskFacts t, SeasonFacts s, Instant now) {
            return new Decision(
                "system:test-deadlines",
                "one",
                Set.of("TALENT_COORDINATOR"),
                "Deadline",
                now.plusSeconds(60),
                false);
          }
        };
    new com.seasonplan.work.application.TaskDeadlineService(
            jobs, tasks, seasons, tx, outbox, audit, policy, Clock.fixed(NOW, ZoneOffset.UTC))
        .runOne();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id=?",
                Integer.class,
                plan))
        .isEqualTo(1);
    var filter =
        new com.seasonplan.audit.api.AuditQueries.Filter(
            plan,
            task.id().toString(),
            "system:test-deadlines",
            com.seasonplan.audit.api.AuditAction.TASK_DEADLINE_EVALUATED,
            null,
            null,
            10,
            0);
    assertThat(auditQueries.search(filter).items())
        .singleElement()
        .satisfies(item -> assertThat(item.payloadHash()).startsWith("sha256-v1:"));
    new com.seasonplan.notification.adapter.out.persistence.JdbcNotificationDeliveryWorker(
            jdbc, mapper, gateway, directory, manager, Clock.fixed(NOW, ZoneOffset.UTC))
        .deliverPending();
    assertThat(inbox.findLatestByRecipient(user))
        .extracting("eventType")
        .containsExactly("TASK_DEADLINE_EVALUATED");
    jdbc.update("update magic_tasks set status='COMPLETED' where id=?", task.id());
    new com.seasonplan.work.application.TaskDeadlineService(
            new com.seasonplan.work.adapter.out.persistence.JdbcTaskDeadlineJobs(jdbc),
            tasks,
            seasons,
            tx,
            outbox,
            audit,
            new com.seasonplan.work.application.UnavailableTaskDeadlinePolicy(),
            Clock.fixed(NOW.plusSeconds(100), ZoneOffset.UTC))
        .runOne();
    assertThat(jobs.claim(NOW.plusSeconds(2000))).isEmpty();
    assertThatThrownBy(() -> jdbc.update("update task_deadline_receipts set receipt='changed'"))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }
}
