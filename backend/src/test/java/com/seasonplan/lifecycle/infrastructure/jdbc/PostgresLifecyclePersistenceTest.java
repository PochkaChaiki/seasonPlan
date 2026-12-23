package com.seasonplan.lifecycle.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.audit.adapter.out.persistence.JdbcAuditLogRepository;
import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.lifecycle.service.SeasonPlanTestFixture;
import com.seasonplan.monitoring.api.MetricHistoryQueries;
import com.seasonplan.monitoring.application.MonitoringService.Measurement;
import com.seasonplan.monitoring.application.port.MetricAssessmentPolicy;
import com.seasonplan.notification.adapter.out.persistence.JdbcNotificationDeliveryGateway;
import com.seasonplan.notification.adapter.out.persistence.JdbcNotificationDeliveryWorker;
import com.seasonplan.notification.adapter.out.persistence.JdbcNotificationOutbox;
import com.seasonplan.notification.api.NotificationDeliveryGateway;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.pollen.application.PollenService;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.NaturalCalendarValidation;
import com.seasonplan.reference.application.port.NaturalCalendarClient;
import com.seasonplan.reporting.adapter.out.persistence.JdbcSeasonReportRepository;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.response.adapter.out.persistence.JdbcResponseHistoryRepository;
import com.seasonplan.response.api.MetricReactions;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.adapter.out.persistence.JdbcSeasonPlanRepository;
import com.seasonplan.season.application.SeasonPlanService;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.application.MagicTaskService;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@org.springframework.test.annotation.DirtiesContext(
    classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class PostgresLifecyclePersistenceTest {
  /** Close workers and datasource before the Testcontainers afterAll callback stops PostgreSQL. */
  @org.junit.jupiter.api.AfterAll
  static void closeApplicationBeforeContainerStops(
      org.springframework.context.ConfigurableApplicationContext context) {
    assertThat(postgres.isRunning()).isTrue();
    // Evict through Spring so later test listeners do not access a closed cached context.
    new org.springframework.test.context.TestContextManager(PostgresLifecyclePersistenceTest.class)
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
          .withPassword("seasonplan_test");

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("notifications.initial-delay-ms", () -> "86400000");
    registry.add("integrations.pollen-tree.fake-capacity-grams", () -> "10000");
    registry.add("spring.datasource.url", postgres::getJdbcUrl);
    registry.add("spring.datasource.username", postgres::getUsername);
    registry.add("spring.datasource.password", postgres::getPassword);
    registry.add("spring.liquibase.user", postgres::getUsername);
    registry.add("spring.liquibase.password", postgres::getPassword);
    registry.add("seasonplan.incident-rules.version", () -> "test-v1");
    for (var type : com.seasonplan.response.domain.MagicIncident.Type.values()) {
      registry.add("seasonplan.incident-rules.severity." + type.name(), () -> "HIGH");
    }
    registry.add("seasonplan.execution-rules.version", () -> "test-v1");
    registry.add("seasonplan.execution-rules.required-events", () -> "LAUNCH_VALIDATED");
    for (String metric : java.util.List.of("temperature", "humidity", "pollen_density")) {
      registry.add("seasonplan.execution-rules.metrics." + metric + ".tolerance", () -> "2");
      registry.add("seasonplan.execution-rules.metrics." + metric + ".owner", () -> "test-owner");
      registry.add(
          "seasonplan.execution-rules.metrics." + metric + ".response-seconds", () -> "3600");
    }
  }

  @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
  static class EmergencyMitigationFixture {
    @org.springframework.context.annotation.Bean
    com.seasonplan.season.application.port.EmergencyRestrictionPolicy emergencyMitigationPolicy() {
      return (season, attempt, roles, actor) ->
          new com.seasonplan.season.api.OperationalSeasonControl.Decision(
              attempt.operation()
                      == com.seasonplan.season.api.EmergencyRestrictions.Operation.TASK_COMPLETE
                  && "WATER".equals(attempt.detail())
                  && roles.contains(ActorRole.TALENT_COORDINATOR)
                  && "coordinator".equals(actor),
              "test-water-mitigation-v1",
              "explicit mitigation for the end-to-end test");
    }

    @org.springframework.context.annotation.Bean
    com.seasonplan.season.application.port.ApprovalConditionPolicy approvalConditionPolicy() {
      return new com.seasonplan.season.application.port.ApprovalConditionPolicy() {
        public String version() {
          return "test-calibration-v1";
        }

        public void requireValid(
            com.seasonplan.season.api.SeasonFacts plan,
            com.seasonplan.season.domain.ApprovalCondition condition,
            String reference,
            com.seasonplan.identity.api.CurrentActor actor) {
          if (!"proof".equals(condition.key()) || !"locally-verified-receipt".equals(reference)) {
            throw new com.seasonplan.shared.domain.DomainValidationException(
                Map.of("evidenceReference", List.of("unknown fixture evidence")));
          }
        }
      };
    }

    @org.springframework.context.annotation.Bean
    @org.springframework.context.annotation.Primary
    MetricAssessmentPolicy migrationIndexTestAssessment() {
      return new MetricAssessmentPolicy() {
        public void requireAvailable() {}

        public Assessment evaluate(
            com.seasonplan.season.api.SeasonFacts plan,
            com.seasonplan.monitoring.api.MetricIngestion.Observation observation,
            UUID metricId,
            Instant receivedAt,
            com.seasonplan.identity.api.CurrentActor actor) {
          if (!"test-index-assessment".equals(observation.sourceVersion())) {
            throw new com.seasonplan.monitoring.api.MetricPolicyUnavailableException();
          }
          return new Assessment(
              java.math.BigDecimal.TEN,
              java.math.BigDecimal.ONE,
              java.math.BigDecimal.ZERO,
              false,
              false,
              "test-index-target-v1",
              "test-index-assessment-v1",
              new MetricReactions.Reaction(null, null, null, null));
        }
      };
    }
  }

  @Autowired private org.springframework.test.web.servlet.MockMvc mvc;

  @Test
  void disablesRetainedSessionForLegacyAndOperationalRoutes() throws Exception {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    var plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    var session = sessionUser(planner, ActorRole.FAIRY_PLANNER);
    mvc.perform(get("/season-plans/{id}", plan.id()).with(session)).andExpect(status().isOk());
    jdbc.update("update users set enabled=false where id=?", planner);
    mvc.perform(get("/season-plans/{id}", plan.id()).with(session))
        .andExpect(status().isForbidden());
    mvc.perform(post("/season-plans/{id}/submit", plan.id()).with(session).with(csrf()))
        .andExpect(status().isForbidden());
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.DRAFT);
  }

  @Test
  void appliedRejectionReturnsCurrentSubmittedPlanOnlyOnce() {
    var plan = seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    decide(reservation.id(), false);
    decide(reservation.id(), false);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(seasonPlanService.get(plan.id()).approvalComment()).isEqualTo("decision");
    assertThat(
            jdbc.queryForObject(
                "select comment from audit_log_entries where season_plan_id=? "
                    + "and action='SEASON_PLAN_RETURNED'",
                String.class,
                plan.id()))
        .contains("decision", reservation.id().toString(), "operation=");
    assertThat(
            jdbc.queryForList(
                "select actor_id from audit_log_entries where season_plan_id=? "
                    + "and action='SEASON_PLAN_RETURNED'",
                String.class,
                plan.id()))
        .containsExactly("pollen-1");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where "
                    + "season_plan_id=? and event_type='SEASON_PLAN_RETURNED'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
  }

  @Test
  void rejectionOfReplacementDoesNotAutoReturnWhenPriorFundingMayRemain() {
    var plan = seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var first =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        first.id(), 100, "confirmed", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    var replacement =
        pollenService.requestReservation(plan.id(), 200, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    decide(replacement.id(), false);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id=? "
                    + "and action='SEASON_PLAN_RETURNED'",
                Integer.class,
                plan.id()))
        .isZero();
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    assertThatThrownBy(
            () ->
                seasonPlanService.approve(plan.id(), "approved", ActorRole.CHIEF_GUARDIAN, "chief"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
    var renewed =
        pollenService.requestReservation(
            plan.id(), UUID.randomUUID(), 200, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        renewed.id(), 200, "confirmed", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    assertThat(
            seasonPlanService
                .approve(plan.id(), "approved", ActorRole.CHIEF_GUARDIAN, "chief")
                .status())
        .isEqualTo(SeasonPlanStatus.APPROVED);
  }

  @Test
  void receiptFromAnEarlierReviewCannotReturnResubmittedMaterialOrAuthorizeLiveGetReturn() {
    var plan = seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    var failure =
        new org.springframework.dao.DataAccessResourceFailureException(
            "outbox failed after rejection receipt");
    JdbcNotificationOutbox outboxTarget =
        org.springframework.test.util.AopTestUtils.getTargetObject(reviewOutbox);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw failure;
            })
        .doCallRealMethod()
        .when(outboxTarget)
        .enqueue(any());
    assertThatThrownBy(() -> decide(reservation.id(), false)).isSameAs(failure);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
    assertThat(
            jdbc.queryForObject(
                "select state from pollen_operations where season_plan_id=? "
                    + "and payload->>'kind'='REJECT'",
                String.class,
                plan.id()))
        .isEqualTo("RECEIVED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id=? "
                    + "and action in "
                    + "('SEASON_PLAN_RETURNED','POLLEN_RESERVATION_REJECTED')",
                Integer.class,
                plan.id()))
        .isZero();
    seasonPlanService.returnForRevision(
        plan.id(), "explicit return", ActorRole.CHIEF_GUARDIAN, "chief");
    var resubmitted =
        seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    assertThat(resubmitted.materialRevision()).isEqualTo(plan.materialRevision());
    org.mockito.Mockito.clearInvocations(pollenTree);
    decide(reservation.id(), false);
    decide(reservation.id(), false);
    org.mockito.Mockito.verifyNoInteractions(pollenTree);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    assertThatThrownBy(
            () ->
                seasonPlanService.approve(
                    plan.id(), "cannot approve", ActorRole.CHIEF_GUARDIAN, "chief"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
    assertThat(
            jdbc.queryForList(
                "select comment from audit_log_entries where season_plan_id=? "
                    + "and action='SEASON_PLAN_RETURNED'",
                String.class,
                plan.id()))
        .containsExactly("explicit return");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where "
                    + "season_plan_id=? and event_type='SEASON_PLAN_RETURNED'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
  }

  @Test
  void provisionedTalentsAndAvailabilityConstrainAssignmentAndRescheduling() {
    var plan = approvedSchedulingPlan();
    var base = SeasonPlanTestFixture.validTaskDraft();
    var task =
        magicTaskService.createTask(plan.id(), base, ActorRole.TALENT_COORDINATOR, "coordinator");
    var store =
        new com.seasonplan.work.adapter.out.persistence.JdbcParticipantProvisionRepository(jdbc);
    String unqualified = "unqualified-" + UUID.randomUUID();
    store.insert(
        new com.seasonplan.work.api.ParticipantFacts(
            unqualified, "Unqualified", java.util.Set.of("other"), List.of(task.timeWindow())),
        null,
        "fixture",
        Instant.now(),
        "v1");
    assertThatThrownBy(
            () ->
                magicTaskService.assignFairy(
                    task.id(),
                    unqualified,
                    "LEAD",
                    task.requiredTalent(),
                    AssignmentStatus.PROPOSED,
                    ActorRole.TALENT_COORDINATOR,
                    "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    String available = "available-" + UUID.randomUUID();
    store.insert(
        new com.seasonplan.work.api.ParticipantFacts(
            available,
            "Available",
            java.util.Set.of(task.requiredTalent()),
            List.of(task.timeWindow())),
        null,
        "fixture",
        Instant.now(),
        "v1");
    var assignment =
        magicTaskService.assignFairy(
            task.id(),
            available,
            "LEAD",
            task.requiredTalent(),
            AssignmentStatus.CONFIRMED,
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    var later =
        new com.seasonplan.shared.domain.TimeWindow(
            task.timeWindow().end(), task.timeWindow().end().plusHours(1));
    assertThatThrownBy(
            () ->
                magicTaskService.updateTask(
                    task.id(),
                    new MagicTask(
                        task.title(),
                        task.description(),
                        task.requiredTalent(),
                        later,
                        task.status(),
                        task.category()),
                    ActorRole.TALENT_COORDINATOR,
                    "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    assertThat(magicTaskService.get(task.id()).timeWindow()).isEqualTo(task.timeWindow());
    assertThat(magicTaskService.assignmentsForTask(task.id()))
        .extracting(a -> a.id())
        .containsExactly(assignment.id());
  }

  @Test
  void conditionalEvidenceRequiresOwnerAndCannotBeReplacedByChecklist() throws Exception {
    var plan = seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen");
    pollenService.confirmReservation(
        reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen");
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    var condition =
        new com.seasonplan.season.domain.ApprovalCondition(
            "proof", "Calibration", "Verified receipt", ActorRole.TALENT_COORDINATOR);
    var approved =
        seasonPlanService.approve(
            plan.id(), "conditional", List.of(condition), ActorRole.CHIEF_GUARDIAN, "chief");
    MagicTask base = SeasonPlanTestFixture.validTaskDraft();
    var requirements = approved.executionRules().seasons().get(approved.seasonType());
    var requiredRoles = new java.util.TreeSet<>(requirements.roles());
    for (String category : new java.util.TreeSet<>(requirements.categories())) {
      var task =
          magicTaskService.createTask(
              plan.id(),
              new MagicTask(
                  base.title(),
                  base.description(),
                  base.requiredTalent(),
                  base.timeWindow(),
                  com.seasonplan.work.domain.MagicTaskStatus.READY,
                  category),
              ActorRole.TALENT_COORDINATOR,
              "coordinator");
      String role = requiredRoles.isEmpty() ? "LEAD" : requiredRoles.pollFirst();
      magicTaskService.assignFairy(
          task.id(),
          UUID.randomUUID().toString(),
          role,
          task.requiredTalent(),
          AssignmentStatus.CONFIRMED,
          ActorRole.TALENT_COORDINATOR,
          "coordinator");
      magicTaskService.updateTask(
          task.id(),
          new MagicTask(
              task.title(),
              task.description(),
              task.requiredTalent(),
              task.timeWindow(),
              com.seasonplan.work.domain.MagicTaskStatus.READY,
              category),
          ActorRole.TALENT_COORDINATOR,
          "coordinator");
    }
    for (var item : approved.readinessChecklist()) {
      seasonPlanService.completeItem(
          plan.id(), item.key(), ActorRole.TALENT_COORDINATOR, "coordinator");
    }
    seasonPlanService.completeItem(plan.id(), "proof", ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(seasonPlanService.calculateChecklist(plan.id())).containsOnlyKeys("proof");
    assertThatThrownBy(
            () ->
                seasonPlanService.markRitualReady(
                    plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    UUID owner = insertNotificationUser(ActorRole.TALENT_COORDINATOR, true);
    UUID other = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    var path = "/season-plans/{id}/approval-conditions/proof/evidence";
    var body =
        "{\"materialRevision\":"
            + approved.materialRevision()
            + ",\"evidenceReference\":\"locally-verified-receipt\"}";
    mvc.perform(
            post(path, plan.id())
                .with(sessionUser(other, ActorRole.CHIEF_GUARDIAN))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    var ownerSession = sessionUser(owner, ActorRole.TALENT_COORDINATOR);
    mvc.perform(
            post(path, plan.id())
                .with(ownerSession)
                .with(csrf())
                .contentType("application/json")
                .content(body.replace("locally-verified-receipt", "unverified")))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post(path, plan.id())
                .with(ownerSession)
                .with(csrf())
                .contentType("application/json")
                .content(
                    body.replace(
                        "\"materialRevision\":" + approved.materialRevision(),
                        "\"materialRevision\":999")))
        .andExpect(status().isBadRequest());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(
              post(path, plan.id())
                  .with(ownerSession)
                  .with(csrf())
                  .contentType("application/json")
                  .content(body))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.actorId").value(owner.toString()))
          .andExpect(jsonPath("$.policyVersion").value("test-calibration-v1"));
    }
    assertThat(seasonPlanService.calculateChecklist(plan.id())).isEmpty();
    assertThat(
            seasonPlanService
                .markRitualReady(plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator")
                .status())
        .isEqualTo(SeasonPlanStatus.RITUAL_READY);
    assertThat(
            jdbc.queryForObject(
                "select payload::text from season_readiness_evidence where season_plan_id=?",
                String.class,
                plan.id()))
        .contains("locally-verified-receipt", "test-calibration-v1");
    assertThat(
            jdbc.queryForList(
                "select actor_id from audit_log_entries where season_plan_id=? "
                    + "and action='APPROVAL_CONDITION_SATISFIED'",
                String.class,
                plan.id()))
        .containsExactly(owner.toString());
  }

  @Test
  void calendarRenewalRequiresChiefAndLeavesApprovalAndMaterialUntouched() throws Exception {
    var plan = approvedSchedulingPlan();
    UUID chief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    UUID coordinator = insertNotificationUser(ActorRole.TALENT_COORDINATOR, true);
    var path = "/season-plans/{id}/calendar-renewals";
    var body = "{\"materialRevision\":" + plan.materialRevision() + "}";
    mvc.perform(
            post(path, plan.id())
                .with(sessionUser(coordinator, ActorRole.TALENT_COORDINATOR))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    mvc.perform(
            post(path, plan.id())
                .with(sessionUser(chief, ActorRole.CHIEF_GUARDIAN))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isServiceUnavailable());
    assertThat(seasonPlanService.get(plan.id()).editVersion()).isEqualTo(plan.editVersion());
  }

  @Test
  void selfConfirmationRejectsLegacyAssignmentWhenLinkedParticipantIsUnavailable() {
    var plan = approvedSchedulingPlan();
    var task =
        magicTaskService.createTask(
            plan.id(),
            SeasonPlanTestFixture.validTaskDraft(),
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    String participant = "self-" + UUID.randomUUID();
    final var proposed =
        magicTaskService.assignFairy(
            task.id(),
            participant,
            "LEAD",
            task.requiredTalent(),
            AssignmentStatus.PROPOSED,
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    UUID account = insertNotificationUser(ActorRole.FAIRY_PARTICIPANT, true);
    // Seed historical directory facts; new registrations cannot claim legacy assignments.
    jdbc.update(
        "insert into work_participants (id, display_name) values (?, 'Unavailable')", participant);
    jdbc.update(
        "insert into work_participant_talents (participant_id, talent) values (?, ?)",
        participant,
        task.requiredTalent());
    jdbc.update(
        "insert into work_participant_accounts (participant_id, account_id) values (?, ?)",
        participant,
        account);
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            account, "participant", java.util.Set.of(ActorRole.FAIRY_PARTICIPANT));
    assertThatThrownBy(() -> assignmentParticipation.confirm(task.id(), proposed.id(), actor))
        .isInstanceOfSatisfying(
            com.seasonplan.shared.domain.DomainValidationException.class,
            error -> assertThat(error.fieldErrors()).containsOnlyKeys("availability"));
    assertThat(magicTaskService.assignmentsForTask(task.id()).get(0).status())
        .isEqualTo(AssignmentStatus.PROPOSED);
  }

  @Autowired private com.seasonplan.work.api.AssignmentParticipation assignmentParticipation;

  @Test
  void chiefSanctionIsDurableAndDoesNotStartRitual() throws Exception {
    var plan = approvedSchedulingPlan();
    UUID chief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    UUID coordinator = insertNotificationUser(ActorRole.TALENT_COORDINATOR, true);
    var path = "/season-plans/{id}/ritual-sanctions";
    var operation = UUID.randomUUID();
    var body =
        objectMapper.writeValueAsString(
            Map.of("materialRevision", plan.materialRevision(), "operationId", operation));
    mvc.perform(
            post(path, plan.id())
                .with(sessionUser(coordinator, ActorRole.TALENT_COORDINATOR))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    mvc.perform(
            post(path, plan.id())
                .with(sessionUser(chief, ActorRole.CHIEF_GUARDIAN))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.actorId").value(chief.toString()));
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.APPROVED);
    assertThat(rituals.forPlan(plan.id())).isEmpty();
    assertThat(
            jdbc.queryForList(
                "select actor_id from audit_log_entries where season_plan_id=? "
                    + "and action='RITUAL_LAUNCH_SANCTIONED'",
                String.class,
                plan.id()))
        .containsExactly(chief.toString());
  }

  @Test
  void seasonSearchUsesLiteralFiltersStablePagesAndActiveSession() throws Exception {
    UUID owner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    UUID disabled = insertNotificationUser(ActorRole.FAIRY_PLANNER, false);
    var draft = uniquePlanDraft();
    var otherDraft = uniquePlanDraft();
    var first = seasonPlanService.createDraft(draft, ActorRole.FAIRY_PLANNER, owner.toString());
    var second =
        seasonPlanService.createDraft(otherDraft, ActorRole.FAIRY_PLANNER, owner.toString());
    jdbc.update(
        "update season_plans set created_at = '2025-01-01Z' where id in (?, ?)",
        first.id(),
        second.id());
    var ids =
        java.util.stream.Stream.of(first.id().toString(), second.id().toString())
            .sorted(java.util.Comparator.reverseOrder())
            .toList();
    final String territory = draft.targetTerritories().get(0);
    var session = sessionUser(owner, ActorRole.FAIRY_PLANNER);
    mvc.perform(get("/season-plans/search")).andExpect(status().isUnauthorized());
    mvc.perform(get("/season-plans/search").with(sessionUser(disabled, ActorRole.FAIRY_PLANNER)))
        .andExpect(status().isForbidden());
    for (int offset = 0; offset < 2; offset++) {
      mvc.perform(
              get("/season-plans/search")
                  .with(session)
                  .param("status", "DRAFT")
                  .param("user", owner.toString())
                  .param("q", draft.seasonType().toLowerCase(java.util.Locale.ROOT))
                  .param("limit", "1")
                  .param("offset", String.valueOf(offset)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.items[0].id").value(ids.get(offset)))
          .andExpect(jsonPath("$.items.length()").value(1))
          .andExpect(jsonPath("$.hasMore").value(offset == 0));
    }
    mvc.perform(
            get("/season-plans/search")
                .with(session)
                .param("q", first.id().toString())
                .param("territory", territory))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(first.id().toString()));
    mvc.perform(
            get("/season-plans/search")
                .with(session)
                .param("q", "%")
                .param("user", owner.toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(get("/season-plans/search").with(session).param("offset", "100001"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/season-plans").with(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").isArray());
    mvc.perform(get("/season-plans/{id}/material-history/page", first.id()).with(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].stamp.number").value(1));
    mvc.perform(
            get("/season-plans/{id}/material-history/page", first.id())
                .with(
                    sessionUser(
                        insertNotificationUser(ActorRole.FAIRY_PLANNER, true),
                        ActorRole.FAIRY_PLANNER)))
        .andExpect(status().isForbidden());
  }

  @Test
  void taskAndMeasurementPagesReadBoundedRowsAndDashboardUsesLocalEvidence() throws Exception {
    UUID owner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    var plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, owner.toString());
    final var session = sessionUser(owner, ActorRole.FAIRY_PLANNER);
    jdbc.update(
        """
        insert into magic_tasks (id,season_plan_id,title,required_talent,starts_at,ends_at,status,category,created_by,updated_by)
        select md5(? || ':task:' || n)::uuid,?, 'Task ' || n, 'water', '2000-01-01Z', '2000-01-02Z',
            case when n = 1002 then 'COMPLETED' else 'TODO' end, 'WATER', 'fixture', 'fixture'
          from generate_series(1,1002) n
        """,
        plan.id().toString(),
        plan.id());
    jdbc.update(
        """
        insert into fairy_assignments(id,magic_task_id,fairy_id,role,talent,status,created_by,updated_by)
        values (?,md5(? || ':task:1001')::uuid,'local-participant','role','water','PROPOSED','fixture','fixture')
        """,
        UUID.randomUUID(),
        plan.id().toString());
    jdbc.update(
        """
        insert into climate_metrics(id,season_plan_id,metric_key,metric_value,unit,source,source_event_id,target_value,tolerance,measured_at,canonical)
        select md5(? || ':metric:' || n)::uuid, ?, 'temperature', n, 'CELSIUS', 'fixture', ? || ':' || n,
               10, 2, '2025-01-01 00:00:00+00'::timestamptz + n * interval '1 second', true
        from generate_series(1,1002) n
        """,
        plan.id().toString(),
        plan.id(),
        plan.id().toString());
    commandTransaction.execute(
        plan.id(),
        () -> {
          UUID observed = UUID.randomUUID();
          jdbc.update(
              """
              insert into climate_metrics(id,season_plan_id,metric_key,metric_value,unit,source,source_event_id,target_value,tolerance,
                  measured_at,canonical,assessment_score,assessment_deviating,assessment_critical)
              values (?,?,'humidity',35,'PERCENT','fixture',?,40,2,'2025-02-01Z',true,2.5,true,false)
              """,
              observed,
              plan.id(),
              observed.toString());
          jdbc.update(
              """
              insert into measurement_evidence(metric_id,territory,source_version,received_at,actor_id,target_revision,rule_version,policy_version)
              values (?,?,'fixture-v1','2025-02-02Z',?,?,'fixture-rule','fixture-assessment')
              """,
              observed,
              plan.targetTerritories().get(0),
              owner.toString(),
              plan.materialRevision());
          return null;
        });
    mvc.perform(
            get("/season-plans/{id}/measurements/page", plan.id())
                .with(session)
                .param("territory", plan.targetTerritories().get(0))
                .param("from", "2025-02-01T00:00:00Z")
                .param("to", "2025-02-02T00:00:00Z"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].assessment.score").value(2.5))
        .andExpect(jsonPath("$.items[0].evidence.policyVersion").value("fixture-assessment"));
    mvc.perform(
            get("/season-plans/{id}/tasks/page", plan.id())
                .with(session)
                .param("limit", "2")
                .param("offset", "999")
                .param("status", "TODO"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.hasMore").value(false));
    mvc.perform(
            get("/season-plans/{id}/tasks/page", plan.id())
                .with(session)
                .param("talent", "water")
                .param("assignee", "local-participant"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].title").value("Task 1001"))
        .andExpect(jsonPath("$.items.length()").value(1));
    mvc.perform(
            get("/season-plans/{id}/measurements/page", plan.id())
                .with(session)
                .param("metric", "temperature")
                .param("limit", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].metric.value").value(1002))
        .andExpect(jsonPath("$.items[0].evidence").doesNotExist())
        .andExpect(jsonPath("$.hasMore").value(true));
    mvc.perform(
            get("/season-plans/{id}/measurements/page", plan.id())
                .with(session)
                .param("metric", "temperature")
                .param("limit", "2")
                .param("offset", "1001"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].metric.value").value(1))
        .andExpect(jsonPath("$.hasMore").value(false));
    var incidentId = UUID.randomUUID();
    jdbc.update(
        """
        insert into magic_incidents(id,season_plan_id,incident_type,severity,status,cause,consequences,opened_by,canonical)
        values (?,?,'CLIMATE','CRITICAL','OPEN','fixture','fixture','fixture',true)
        """,
        incidentId,
        plan.id());
    mvc.perform(
            get("/season-plans/{id}/incidents/page", plan.id())
                .with(session)
                .param("severity", "CRITICAL")
                .param("status", "OPEN"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].id").value(incidentId.toString()));
    jdbc.update(
        """
        insert into pollen_operations(id,season_plan_id,material_revision,payload,state,created_at)
        values (?,?,?,jsonb_build_object('kind','REQUEST','planId',?::text,'materialRevision',?::bigint,'amount',900),'UNKNOWN',now())
        """,
        UUID.randomUUID(),
        plan.id(),
        plan.materialRevision(),
        plan.id().toString(),
        plan.materialRevision());
    org.mockito.Mockito.clearInvocations(pollenTree);
    long auditCount =
        jdbc.queryForObject(
            "select count(*) from audit_log_entries where season_plan_id = ?",
            Long.class,
            plan.id());
    mvc.perform(get("/season-plans/{id}/dashboard", plan.id()).with(session).param("limit", "2"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.season.status").value("DRAFT"))
        .andExpect(jsonPath("$.pollen.asOf").exists())
        .andExpect(jsonPath("$.pollen.reservationPending").value(true))
        .andExpect(jsonPath("$.pollen.reservation").doesNotExist())
        .andExpect(jsonPath("$.hasCriticalIncident").value(true))
        .andExpect(jsonPath("$.activeIncidents.items[0].id").value(incidentId.toString()))
        .andExpect(jsonPath("$.overdueTasks.items.length()").value(2))
        .andExpect(jsonPath("$.overdueTasks.hasMore").value(true))
        .andExpect(jsonPath("$.latestMetrics[1].metric.value").value(1002));
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = ?",
                Long.class,
                plan.id()))
        .isEqualTo(auditCount);
    org.mockito.Mockito.verifyNoInteractions(pollenTree);
    mvc.perform(get("/season-plans/{id}/dashboard", UUID.randomUUID()).with(session))
        .andExpect(status().isNotFound());
  }

  @Test
  void migrationIndexIsIngestedAndImportedWithExplicitDimensionlessUnit() throws Exception {
    UUID balancer = insertNotificationUser(ActorRole.CLIMATE_BALANCER, true);
    var session = sessionUser(balancer, ActorRole.CLIMATE_BALANCER);
    var plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    String territory = plan.targetTerritories().get(0);
    var observation =
        new com.seasonplan.monitoring.api.MetricIngestion.Observation(
            territory,
            "manual",
            UUID.randomUUID().toString(),
            "test-index-assessment",
            "migration_index",
            "INDEX",
            new java.math.BigDecimal("12.5"),
            Instant.parse("2025-02-01T00:00:00Z"));
    var imported =
        new com.seasonplan.monitoring.api.MetricIngestion.Observation(
            territory,
            "fixture-sensor",
            UUID.randomUUID().toString(),
            "test-index-assessment",
            "migration_index",
            "INDEX",
            new java.math.BigDecimal("13.5"),
            observation.observedAt().plusSeconds(1));
    mvc.perform(
            post("/season-plans/{id}/measurements", plan.id())
                .with(session)
                .with(csrf())
                .contentType("application/json")
                .content(objectMapper.writeValueAsString(observation)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.evidence.observation.unit").value("INDEX"));
    mvc.perform(
            post("/season-plans/{id}/measurement-imports", plan.id())
                .with(session)
                .with(csrf())
                .contentType("application/json")
                .content(
                    objectMapper.writeValueAsString(Map.of("observations", List.of(imported)))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].evidence.observation.metric").value("migration_index"));
    mvc.perform(
            get("/season-plans/{id}/measurements/page", plan.id())
                .with(session)
                .param("metric", "migration_index")
                .param("territory", territory))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].metric.value").value(13.5))
        .andExpect(jsonPath("$.items[0].assessment.score").value(0));
    mvc.perform(get("/season-plans/{id}/dashboard", plan.id()).with(session))
        .andExpect(status().isForbidden());
    UUID chief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    mvc.perform(
            get("/season-plans/{id}/dashboard", plan.id())
                .with(sessionUser(chief, ActorRole.CHIEF_GUARDIAN)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latestMetrics.length()").value(1))
        .andExpect(
            jsonPath("$.latestMetrics[0].evidence.observation.eventId").value(imported.eventId()));
    mvc.perform(
            get("/season-plans/{id}/measurements/page", plan.id())
                .with(session)
                .param("metric", "migration_index")
                .param("territory", "other"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(
            post("/season-plans/{id}/measurements", plan.id())
                .with(session)
                .with(csrf())
                .contentType("application/json")
                .content(
                    objectMapper
                        .writeValueAsString(observation)
                        .replace("\"INDEX\"", "\"CELSIUS\"")))
        .andExpect(status().isBadRequest());
    assertThatThrownBy(
            () ->
                jdbc.update(
                    """
                    insert into climate_metrics(id,season_plan_id,metric_key,metric_value,unit,source,source_event_id,
                                                target_value,tolerance,measured_at,canonical)
                    values (?,?,'migration_index',1,'PERCENT','fixture',?,0,1,now(),true)
                    """,
                    UUID.randomUUID(),
                    plan.id(),
                    UUID.randomUUID().toString()))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
        .hasMessageContaining("climate_metrics_canonical_check");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    """
                    insert into climate_metrics(id,season_plan_id,metric_key,metric_value,unit,source,source_event_id,
                                                target_value,tolerance,measured_at,canonical)
                    values (?,?,'migration_index',1,'INDEX','fixture',?,0,1,now(),true)
                    """,
                    UUID.randomUUID(),
                    plan.id(),
                    UUID.randomUUID().toString()))
        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
        .hasMessageContaining("climate_metrics_canonical_check");
  }

  @Test
  void dashboardShowsAppliedPollenReceiptsWithoutAssertingLiveStock() throws Exception {
    UUID guardian = insertNotificationUser(ActorRole.POLLEN_GUARDIAN, true);
    var plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    var reservation =
        pollenService.requestReservation(
            plan.id(), 10, ActorRole.POLLEN_GUARDIAN, guardian.toString());
    pollenService.confirmReservation(
        reservation.id(), 10, "confirmed", ActorRole.POLLEN_GUARDIAN, guardian.toString());
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    pollenService.recordConsumption(
        plan.id(),
        UUID.randomUUID(),
        new java.math.BigDecimal("2.125"),
        ActorRole.POLLEN_GUARDIAN,
        guardian.toString());
    pollenService.recordConsumption(
        plan.id(),
        UUID.randomUUID(),
        new java.math.BigDecimal("3"),
        ActorRole.POLLEN_GUARDIAN,
        guardian.toString());
    org.mockito.Mockito.clearInvocations(pollenTree);
    mvc.perform(
            get("/season-plans/{id}/dashboard", plan.id())
                .with(sessionUser(guardian, ActorRole.POLLEN_GUARDIAN)))
        .andExpect(status().isForbidden());
    UUID chief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    mvc.perform(
            get("/season-plans/{id}/dashboard", plan.id())
                .with(sessionUser(chief, ActorRole.CHIEF_GUARDIAN)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pollen.materialRevision").value(1))
        .andExpect(jsonPath("$.pollen.reservation.receipt.id").value(reservation.id().toString()))
        .andExpect(jsonPath("$.pollen.reservation.receipt.requestedAmount").value(10))
        .andExpect(jsonPath("$.pollen.reservation.receipt.confirmedAmount").value(10))
        .andExpect(jsonPath("$.pollen.recordedConsumptionGrams").value(5.125))
        .andExpect(jsonPath("$.pollen.reservationPending").value(false))
        .andExpect(jsonPath("$.pollen.consumptionPending").value(false));
    org.mockito.Mockito.verifyNoInteractions(pollenTree);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "/presentation"})
  void plannerReportCommandUsesAccountOwnershipAndRecordsTheSessionUsername(String suffix)
      throws Exception {
    UUID account = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    String username = "planner-" + account;
    var plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, account.toString());
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    var reportStore = new JdbcSeasonReportRepository(jdbc, objectMapper);
    var snapshot =
        new SeasonReport.Snapshot(
            plan.seasonType(),
            "fixture",
            List.of(),
            Map.of(),
            Map.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null);
    var source =
        new SeasonReport(
            UUID.randomUUID(),
            plan.id(),
            1,
            "Source",
            snapshot,
            snapshot.blockers(),
            SeasonReport.Status.DRAFT,
            "chief",
            Instant.now(),
            null,
            null);
    reportStore.saveDraft(source);
    String body =
        objectMapper.writeValueAsString(
            Map.of("title", "Planner review", "sourceReportId", source.id()));
    String path = "/season-plans/{id}/reports" + suffix;

    mvc.perform(
            post(path, plan.id())
                .with(sessionUser(account, username, ActorRole.FAIRY_PLANNER))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.createdBy").value(username))
        .andExpect(jsonPath("$.title").value("Planner review"))
        .andExpect(jsonPath("$.version").value(2))
        .andExpect(jsonPath("$.kpiEvidence").doesNotHaveJsonPath());
    mvc.perform(
            post(path, plan.id())
                .with(
                    sessionUser(
                        insertNotificationUser(ActorRole.FAIRY_PLANNER, true),
                        account.toString(),
                        ActorRole.FAIRY_PLANNER))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    mvc.perform(
            post(path, plan.id())
                .with(sessionUser(account, username, ActorRole.TALENT_COORDINATOR))
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    var reports = reportStore.history(plan.id());
    assertThat(reports).hasSize(2);
    if (!suffix.isEmpty()) {
      assertThat(reports.get(1).snapshot()).isEqualTo(source.snapshot());
    }
    assertThat(
            jdbc.queryForList(
                "select actor_id from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_REPORT_GENERATED'",
                String.class,
                plan.id()))
        .containsExactly(username);

    var legacy =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, username);
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", legacy.id());
    reportStore.saveDraft(
        new SeasonReport(
            UUID.randomUUID(),
            legacy.id(),
            1,
            "Legacy source",
            snapshot,
            snapshot.blockers(),
            SeasonReport.Status.DRAFT,
            "chief",
            Instant.now(),
            null,
            null));
    var legacySource = reportStore.latestDraft(legacy.id()).orElseThrow();
    mvc.perform(
            post(path, legacy.id())
                .with(sessionUser(account, username, ActorRole.FAIRY_PLANNER))
                .with(csrf())
                .contentType("application/json")
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("title", "Legacy review", "sourceReportId", legacySource.id()))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.createdBy").value(username));
  }

  @Test
  void responseAndReportHistoryPageHonorScopeAndReportPermissions() throws Exception {
    UUID chief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    var plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    final var chiefSession = sessionUser(chief, ActorRole.CHIEF_GUARDIAN);
    var reportStore = new JdbcSeasonReportRepository(jdbc, objectMapper);
    var snapshot =
        new SeasonReport.Snapshot(
            plan.seasonType(),
            "fixture",
            List.of(),
            Map.of(),
            Map.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null);
    var first =
        new SeasonReport(
            UUID.randomUUID(),
            plan.id(),
            1,
            "First report",
            snapshot,
            snapshot.blockers(),
            SeasonReport.Status.DRAFT,
            chief.toString(),
            Instant.now(),
            null,
            null);
    var second =
        new SeasonReport(
            UUID.randomUUID(),
            plan.id(),
            2,
            "Second report",
            snapshot,
            snapshot.blockers(),
            SeasonReport.Status.DRAFT,
            chief.toString(),
            first.createdAt(),
            null,
            null);
    reportStore.saveDraft(first);
    reportStore.saveDraft(second);
    var instant = Instant.parse("2025-01-01T00:00:00Z");
    var incident =
        new MagicIncident(
            UUID.randomUUID(),
            plan.id(),
            MagicIncident.Type.CLIMATE,
            MagicIncident.Severity.HIGH,
            MagicIncident.Status.OPEN,
            "cause",
            "consequences",
            chief.toString(),
            instant);
    incidents.save(incident);
    var responseStore = new JdbcResponseHistoryRepository(jdbc, objectMapper);
    for (int n = 1; n <= 2; n++) {
      UUID operation = UUID.randomUUID();
      var change =
          new ResponseCommands.Command(
              operation,
              plan.id(),
              ResponseCommands.Kind.UPDATE_DETAILS,
              incident.id(),
              null,
              null,
              null,
              "cause-" + n,
              "consequences",
              null,
              null,
              null,
              null,
              null);
      responseStore.insert(
          new ResponseCommands.Change(
              change, chief.toString(), instant.plusSeconds(n), "fixture", incident, null));
    }
    mvc.perform(
            get("/season-plans/{id}/response-history/page", plan.id())
                .with(chiefSession)
                .param("incidentId", incident.id().toString())
                .param("limit", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].command.cause").value("cause-2"))
        .andExpect(jsonPath("$.hasMore").value(true));
    mvc.perform(
            get("/season-plans/{id}/response-history/page", plan.id())
                .with(chiefSession)
                .param("incidentId", UUID.randomUUID().toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(
            get("/season-plans/{id}/incidents/page", plan.id())
                .with(chiefSession)
                .param("severity", "HIGH"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].cause").value("cause-2"));
    mvc.perform(get("/season-plans/{id}/dashboard", plan.id()).with(chiefSession))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activeIncidents.items[0].cause").value("cause-2"));
    mvc.perform(
            get("/season-plans/{id}/reports/page", plan.id())
                .with(chiefSession)
                .param("limit", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].version").value(2))
        .andExpect(jsonPath("$.items[0].snapshot").doesNotExist())
        .andExpect(jsonPath("$.hasMore").value(true));
    mvc.perform(
            get("/season-plans/{id}/reports/page", plan.id())
                .with(sessionUser(planner, ActorRole.FAIRY_PLANNER))
                .param("limit", "1")
                .param("offset", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].title").value(first.title()))
        .andExpect(jsonPath("$.hasMore").value(false));
    var other =
        sessionUser(insertNotificationUser(ActorRole.FAIRY_PLANNER, true), ActorRole.FAIRY_PLANNER);
    mvc.perform(get("/season-plans/{id}/reports/page", plan.id()).with(other))
        .andExpect(status().isForbidden());
    mvc.perform(get("/season-plans/{id}/reports/page", UUID.randomUUID()).with(chiefSession))
        .andExpect(status().isNotFound());
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    mvc.perform(
            post("/season-plans/{id}/reports", plan.id())
                .with(chiefSession)
                .with(csrf())
                .contentType("application/json")
                .content("{\"title\":\"Current incident evidence\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.snapshot.incidents[0].cause").value("cause-2"));
    assertThat(incidents.find(incident.id()).orElseThrow().cause()).isEqualTo("cause");
  }

  @Test
  void submittedPlanResolvesChiefRoleToActiveInboxUsers() throws Exception {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    UUID chief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    UUID secondChief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    final UUID disabled = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, false);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, planner.toString());
    org.awaitility.Awaitility.await()
        .atMost(java.time.Duration.ofSeconds(30))
        .untilAsserted(
            () -> {
              deliveryWorker.deliverPending();
              for (UUID recipient : java.util.List.of(chief, secondChief)) {
                assertThat(notificationInbox.findLatestByRecipient(recipient))
                    .anyMatch(
                        item ->
                            plan.id().equals(item.seasonPlanId())
                                && "SEASON_PLAN_SUBMITTED".equals(item.eventType()));
              }
            });
    assertThat(notificationInbox.findLatestByRecipient(planner)).isEmpty();
    assertThat(notificationInbox.findLatestByRecipient(disabled)).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_inbox where season_plan_id "
                    + "= ? and recipient = 'CHIEF_GUARDIAN'",
                Integer.class,
                plan.id()))
        .isZero();
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/notifications")
                .param("recipient", chief.toString())
                .with(sessionUser(planner, ActorRole.FAIRY_PLANNER)))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().json("[]"));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                    "/notifications")
                .with(sessionUser(chief, ActorRole.CHIEF_GUARDIAN)))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$[0].eventType")
                .value("SEASON_PLAN_SUBMITTED"));
  }

  @Test
  void insufficientCapacityNotifiesPlannerOnceAcrossProviderDenialReplay() {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    UUID guardian = insertNotificationUser(ActorRole.POLLEN_GUARDIAN, true);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, planner.toString());
    UUID requestId = UUID.randomUUID();
    for (int i = 0; i < 2; i++) {
      assertThatThrownBy(
              () ->
                  pollenService.requestReservation(
                      plan.id(),
                      requestId,
                      Integer.MAX_VALUE,
                      ActorRole.POLLEN_GUARDIAN,
                      guardian.toString()))
          .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    }
    deliveryWorker.deliverPending();
    assertThat(notificationInbox.findLatestByRecipient(planner))
        .filteredOn(item -> plan.id().equals(item.seasonPlanId()))
        .extracting("eventType")
        .containsExactly("POLLEN_CAPACITY_DEFICIT");
    assertThat(pollenTree.findLatestBySeasonPlanId(plan.id())).isEmpty();
  }

  @Test
  void configuredPollenConsumptionUsesRealTransactionalOutbox() {
    UUID guardian = insertNotificationUser(ActorRole.POLLEN_GUARDIAN, true);
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    var reservation =
        pollenService.requestReservation(
            plan.id(), 10, ActorRole.POLLEN_GUARDIAN, guardian.toString());
    pollenService.confirmReservation(
        reservation.id(), 10, "confirmed", ActorRole.POLLEN_GUARDIAN, guardian.toString());
    // The legacy ACTIVE fixture keeps this test focused on installed owner/outbox wiring.
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    var usage =
        pollenService.recordConsumption(
            plan.id(),
            UUID.randomUUID(),
            new java.math.BigDecimal("8"),
            ActorRole.POLLEN_GUARDIAN,
            guardian.toString());
    assertThat(usage.actualGrams()).isEqualByComparingTo("8");
    deliveryWorker.deliverPending();
    assertThat(notificationInbox.findLatestByRecipient(guardian))
        .filteredOn(item -> plan.id().equals(item.seasonPlanId()))
        .hasSize(1);
  }

  @Test
  void proposedAssignmentNotifiesLinkedParticipantWithoutTreatingLabelAsAccount() {
    UUID participant = insertNotificationUser(ActorRole.FAIRY_PARTICIPANT, true);
    String fairyId = "fairy-" + UUID.randomUUID();
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    jdbc.update("update season_plans set status = 'APPROVED' where id = ?", plan.id());
    MagicTask task =
        magicTaskService.createTask(
            plan.id(),
            SeasonPlanTestFixture.validTaskDraft(),
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    new com.seasonplan.work.adapter.out.persistence.JdbcParticipantProvisionRepository(jdbc)
        .insert(
            new com.seasonplan.work.api.ParticipantFacts(
                fairyId,
                "Fairy",
                java.util.Set.of(task.requiredTalent()),
                List.of(task.timeWindow())),
            participant,
            "fixture",
            Instant.now(),
            "v1");
    magicTaskService.assignFairy(
        task.id(),
        fairyId,
        "TEST",
        task.requiredTalent(),
        AssignmentStatus.PROPOSED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    magicTaskService.assignFairy(
        task.id(),
        participant.toString(),
        "TEST",
        task.requiredTalent(),
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where "
                    + "season_plan_id=? and "
                    + "event_type='ASSIGNMENT_CONFIRMATION_REQUESTED'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
    // A shared database may have older jobs ahead of this event. Keep the production batch bound
    // and poll real batches.
    for (int poll = 0;
        poll < 10 && notificationInbox.findLatestByRecipient(participant).isEmpty();
        poll++) {
      deliveryWorker.deliverPending();
    }
    assertThat(notificationInbox.findLatestByRecipient(participant))
        .filteredOn(item -> plan.id().equals(item.seasonPlanId()))
        .extracting("eventType")
        .containsExactly("ASSIGNMENT_CONFIRMATION_REQUESTED");
  }

  @Test
  void unresolvedIntentsRetryThenResolveAndOverlappingTargetsDeduplicate() {
    UUID owner = insertNotificationUser(ActorRole.MAGIC_ANOMALY_CONTROLLER, true);
    jdbc.update("delete from user_roles where user_id = ?", owner);
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    String key = "test-resolution:" + plan.id();
    var now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    var event =
        new NotificationOutbox.Event(
            key,
            plan.id(),
            "TEST",
            java.util.Set.of(
                ActorRole.MAGIC_ANOMALY_CONTROLLER.name(),
                owner.toString(),
                "old-group@example.invalid"),
            java.util.Set.of(NotificationOutbox.Channel.IN_APP),
            "Recipient test",
            now);
    commandTransaction.execute(
        plan.id(),
        () -> {
          reviewOutbox.enqueue(event);
          return null;
        });
    pollAt(now, notificationGateway);
    assertThat(notificationInbox.findLatestByRecipient(owner))
        .extracting("eventId")
        .containsExactly(key);
    assertThat(
            jdbc.queryForObject(
                "select attempts from notification_recipient_resolutions where "
                    + "event_id=? and intent=?",
                Integer.class,
                key,
                ActorRole.MAGIC_ANOMALY_CONTROLLER.name()))
        .isEqualTo(1);
    jdbc.update(
        "insert into user_roles (user_id, role) values (?, 'MAGIC_ANOMALY_CONTROLLER')", owner);
    UUID newUser = insertNotificationUser(ActorRole.MAGIC_ANOMALY_CONTROLLER, true);
    pollAt(now.plusSeconds(1), notificationGateway);
    assertThat(notificationInbox.findLatestByRecipient(newUser))
        .extracting("eventId")
        .containsExactly(key);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_user_deliveries where event_id=?",
                Integer.class,
                key))
        .isEqualTo(2);
    pollAt(now.plusSeconds(86400), notificationGateway);
    assertThat(
            jdbc.queryForObject(
                "select status from notification_recipient_resolutions where "
                    + "event_id=? and intent=?",
                String.class,
                key,
                "old-group@example.invalid"))
        .isEqualTo("EXPIRED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_inbox where event_id=?", Integer.class, key))
        .isEqualTo(2);
  }

  @Test
  void submissionOutboxFailureRollsBackStatusAuditAndResolutionIntents() {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    JdbcNotificationOutbox outboxTarget =
        org.springframework.test.util.AopTestUtils.getTargetObject(reviewOutbox);
    var failure = new org.springframework.dao.DataAccessResourceFailureException("outbox failed");
    org.mockito.Mockito.doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw failure;
            })
        .when(outboxTarget)
        .enqueue(any());
    assertThatThrownBy(
            () ->
                seasonPlanService.submitForApproval(
                    plan.id(), ActorRole.FAIRY_PLANNER, planner.toString()))
        .isSameAs(failure);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_PLAN_SUBMITTED'",
                Integer.class,
                plan.id()))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id = ?",
                Integer.class,
                plan.id()))
        .isZero();
  }

  private void pollAt(java.time.Instant instant, NotificationDeliveryGateway gateway) {
    new JdbcNotificationDeliveryWorker(
            jdbc,
            objectMapper,
            gateway,
            notificationRecipients,
            transactionManager,
            java.time.Clock.fixed(instant, java.time.ZoneOffset.UTC))
        .deliverPending();
  }

  private UUID insertNotificationUser(ActorRole role, boolean enabled) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "insert into users (id, username, display_name, enabled) "
            + "values (?, ?, 'Notification Test', ?)",
        id,
        id.toString(),
        enabled);
    jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role.name());
    return id;
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor sessionUser(
      UUID userId, ActorRole role) {
    return sessionUser(userId, userId.toString(), role);
  }

  private static org.springframework.test.web.servlet.request.RequestPostProcessor sessionUser(
      UUID userId, String username, ActorRole role) {
    return SecurityMockMvcRequestPostProcessors.user(
        new com.seasonplan.identity.adapter.out.spring.LocalUserDetails(
            userId, username, "Test User", "{noop}unused", true, java.util.Set.of(role)));
  }

  @ParameterizedTest(name = "TC-18-6: audit and review scope for {0}")
  @EnumSource(ActorRole.class)
  @Transactional
  void auditAndReviewHistoryRespectRoleAndPlanOwnership(ActorRole role) throws Exception {
    UUID creator = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    UUID actor = role == ActorRole.FAIRY_PLANNER ? creator : insertNotificationUser(role, true);
    var session = sessionUser(actor, role);
    for (UUID owner : List.of(creator, insertNotificationUser(ActorRole.FAIRY_PLANNER, true))) {
      var plan =
          seasonPlanService.createDraft(
              uniquePlanDraft(), ActorRole.FAIRY_PLANNER, owner.toString());
      seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, owner.toString());
      seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
      var before = auditRepository.entriesFor(plan.id());
      assertThat(before).hasSize(3);
      var notifications = outboxSnapshot(plan.id());
      var audit =
          get("/audit-log")
              .param("seasonPlanId", plan.id().toString())
              .param("action", "SEASON_PLAN_CREATED")
              .with(session);
      var history = get("/season-plans/{id}/review-history", plan.id()).with(session);
      if (role == ActorRole.CHIEF_GUARDIAN || actor.equals(owner)) {
        mvc.perform(audit)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].id").value(before.get(0).id().toString()))
            .andExpect(jsonPath("$.items[0].seasonPlanId").value(plan.id().toString()))
            .andExpect(jsonPath("$.items[0].actorId").value(owner.toString()))
            .andExpect(jsonPath("$.items[0].action").value("SEASON_PLAN_CREATED"))
            .andExpect(jsonPath("$.items[0].payloadHash").isNotEmpty());
        mvc.perform(history)
            .andExpect(status().isOk())
            .andExpect(content().json(objectMapper.writeValueAsString(before), true));
      } else {
        if (role == ActorRole.FAIRY_PLANNER) {
          mvc.perform(audit)
              .andExpect(status().isOk())
              .andExpect(jsonPath("$.items").isEmpty())
              .andExpect(jsonPath("$.hasMore").value(false));
        } else {
          mvc.perform(audit)
              .andExpect(status().isForbidden())
              .andExpect(jsonPath("$.items").doesNotExist());
        }
        mvc.perform(history)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$[0]").doesNotExist());
      }
      assertUnchanged(plan.id(), SeasonPlanStatus.VERIFIED, before);
      assertThat(outboxSnapshot(plan.id())).isEqualTo(notifications);
    }
  }

  private List<String> outboxSnapshot(UUID id) {
    return jdbc.queryForList(
        "select o::text from notification_outbox o where season_plan_id=? order by event_id",
        String.class,
        id);
  }

  @Test
  @DisplayName("TC-18-2: no audit write method, even with a valid chief session and CSRF token")
  void auditEndpointRejectsWritesWithoutChangingTheReadResult(
      @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping) throws Exception {
    assertThat(requestMappingHandlerMapping.getHandlerMethods().keySet())
        .filteredOn(mapping -> mapping.getPatternValues().contains("/audit-log"))
        .singleElement()
        .satisfies(
            mapping ->
                assertThat(mapping.getMethodsCondition().getMethods())
                    .containsExactly(RequestMethod.GET));
    var plan = seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner");
    var chief = ActorRole.CHIEF_GUARDIAN;
    var session = sessionUser(insertNotificationUser(chief, true), chief);
    var read = get("/audit-log").param("seasonPlanId", plan.id().toString()).with(session);
    var original =
        mvc.perform(read)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(1))
            .andReturn()
            .getResponse()
            .getContentAsString();
    var id = objectMapper.readTree(original).at("/items/0/id").asText();
    for (String method : List.of("POST", "PUT", "PATCH", "DELETE")) {
      mvc.perform(
              org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                      org.springframework.http.HttpMethod.valueOf(method), "/audit-log")
                  .with(session)
                  .with(csrf())
                  .contentType("application/json")
                  .content(objectMapper.writeValueAsString(Map.of("id", id, "comment", "changed"))))
          .andExpect(status().isMethodNotAllowed());
      assertThat(
              mvc.perform(read)
                  .andExpect(status().isOk())
                  .andReturn()
                  .getResponse()
                  .getContentAsString())
          .isEqualTo(original);
    }
  }

  @Test
  void auditHttpUsesActiveSessionAndFiltersWithStablePages() throws Exception {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    UUID disabled = insertNotificationUser(ActorRole.FAIRY_PLANNER, false);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, planner.toString());
    var get =
        org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/audit-log")
            .param("seasonPlanId", plan.id().toString())
            .param("objectId", plan.id().toString())
            .param("actorId", planner.toString())
            .param("action", "SEASON_PLAN_SUBMITTED")
            .param("from", "2020-01-01T00:00:00Z")
            .param("to", "2099-01-01T00:00:00Z")
            .param("limit", "1");
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/audit-log"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                .isUnauthorized());
    mvc.perform(get.with(sessionUser(disabled, ActorRole.FAIRY_PLANNER)))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                .isForbidden());
    mvc.perform(get.with(sessionUser(planner, ActorRole.FAIRY_PLANNER)))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.items[0].action")
                .value("SEASON_PLAN_SUBMITTED"))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.items[0].payloadHash")
                .isNotEmpty())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.hasMore")
                .value(false));
    mvc.perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/audit-log")
                .param("seasonPlanId", plan.id().toString())
                .param("limit", "1")
                .param("offset", "1")
                .with(sessionUser(planner, ActorRole.FAIRY_PLANNER)))
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath(
                    "$.items[0].action")
                .value("SEASON_PLAN_CREATED"));
  }

  @Test
  void reviewEndpointsReturn404ForMissingPlan() throws Exception {
    UUID missing = UUID.randomUUID();
    var chief =
        new com.seasonplan.identity.adapter.out.spring.LocalUserDetails(
            insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true),
            "chief",
            "Chief",
            "{noop}unused",
            true,
            java.util.Set.of(ActorRole.CHIEF_GUARDIAN));
    for (String action : java.util.List.of("verify", "approve", "return")) {
      var request =
          org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                  "/season-plans/{id}/" + action, missing)
              .with(
                  org.springframework.security.test.web.servlet.request
                      .SecurityMockMvcRequestPostProcessors.user(chief))
              .with(
                  org.springframework.security.test.web.servlet.request
                      .SecurityMockMvcRequestPostProcessors.csrf())
              .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
              .content("{\"comment\":\"reason\"}");
      mvc.perform(request)
          .andExpect(
              org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                  .isNotFound());
    }
  }

  @Test
  void concurrentEditsWithTheSameVersionCommitOnlyOneAndSurviveRepositoryRestart()
      throws Exception {
    var draft =
        seasonPlanService.createDraft(
            SeasonPlanTestFixture.validPlanDraft("edit-owner"),
            ActorRole.FAIRY_PLANNER,
            "edit-owner");
    UUID originalVersion = draft.editVersion();
    var mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
    var restarted = new JdbcSeasonPlanRepository(jdbc, mapper);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    var ready = new java.util.concurrent.CyclicBarrier(2);
    java.util.concurrent.Callable<String> edit =
        () -> {
          ready.await(10, java.util.concurrent.TimeUnit.SECONDS);
          try {
            return seasonPlanService
                .updateDraft(
                    draft.id(),
                    originalVersion,
                    SeasonPlanTestFixture.validPlanDraft("edit-owner"),
                    ActorRole.FAIRY_PLANNER,
                    "edit-owner")
                .editVersion()
                .toString();
          } catch (com.seasonplan.season.api.StalePlanEditException stale) {
            return "stale";
          }
        };
    try {
      var first = pool.submit(edit);
      var second = pool.submit(edit);
      var results =
          java.util.List.of(
              first.get(15, java.util.concurrent.TimeUnit.SECONDS),
              second.get(15, java.util.concurrent.TimeUnit.SECONDS));
      var persisted = restarted.findById(draft.id()).orElseThrow();
      assertThat(results).containsExactlyInAnyOrder("stale", persisted.editVersion().toString());
      assertThat(persisted.editVersion()).isNotEqualTo(originalVersion);
      assertThat(persisted.materialRevision()).isEqualTo(draft.materialRevision());
      assertThat(restarted.materialHistory(draft.id())).hasSize(1);
    } finally {
      pool.shutdownNow();
    }
  }

  @Autowired private SeasonPlanService seasonPlanService;

  @Autowired private com.seasonplan.season.api.CommandTransaction commandTransaction;

  @Autowired private PollenService pollenService;

  @Autowired private MagicTaskService magicTaskService;

  @Autowired private JdbcTemplate jdbc;

  @Autowired private SeasonPlanRepository seasonPlanRepository;

  @SpyBean private PollenTreeClient pollenTree;

  @SpyBean private JdbcAuditLogRepository auditRepository;

  @SpyBean private JdbcNotificationOutbox reviewOutbox;

  @Test
  void reviewOutboxFailureRollsBackPlanAndAuditAndRetryCommitsAll() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    var failure = new org.springframework.dao.DataAccessResourceFailureException("outbox failed");
    JdbcNotificationOutbox outboxTarget =
        org.springframework.test.util.AopTestUtils.getTargetObject(reviewOutbox);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw failure;
            })
        .doCallRealMethod()
        .when(outboxTarget)
        .enqueue(any());
    assertThatThrownBy(
            () -> seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isSameAs(failure);
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, plan.id()))
        .isEqualTo("SUBMITTED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type <> 'SEASON_PLAN_SUBMITTED'",
                Integer.class,
                plan.id()))
        .isZero();
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, plan.id()))
        .isEqualTo("VERIFIED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select event_type from notification_outbox where "
                    + "season_plan_id = ? and event_type = 'SEASON_PLAN_VERIFIED'",
                String.class,
                plan.id()))
        .isEqualTo("SEASON_PLAN_VERIFIED");
    assertThat(
            jdbc.queryForObject(
                "select recipients::text from notification_outbox where "
                    + "season_plan_id = ? and event_type = 'SEASON_PLAN_VERIFIED'",
                String.class,
                plan.id()))
        .contains("planner-1");
    assertThat(
            jdbc.queryForObject(
                "select channels::text from notification_outbox where "
                    + "season_plan_id = ? and event_type = 'SEASON_PLAN_VERIFIED'",
                String.class,
                plan.id()))
        .contains("IN_APP", "EMAIL");
  }

  @Autowired private com.seasonplan.notification.api.NotificationInboxQueries notificationInbox;

  @Autowired
  private com.seasonplan.notification.api.NotificationRecipientDirectory notificationRecipients;

  @Autowired private NotificationDeliveryGateway notificationGateway;

  @Test
  void inboxQueryIsIsolatedBoundedAndStableNewestFirst() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    UUID owner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    UUID other = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    java.time.Instant time = java.time.Instant.parse("2026-01-01T00:00:00Z");
    String prefix = UUID.randomUUID().toString();
    for (int i = 0; i < 52; i++) {
      String event = prefix + String.format("-%03d", i);
      var occurred = time.plusSeconds(i / 2);
      fixtureInboxItem(plan.id(), owner, event, occurred, "message-" + i);
      if (i == 0) {
        fixtureInboxItem(plan.id(), other, event + "-other", occurred, "other");
      }
    }
    var own = notificationInbox.findLatestByRecipient(owner);
    assertThat(own).hasSize(50);
    assertThat(own.get(0).eventId()).isEqualTo(prefix + "-051");
    assertThat(own.get(1).eventId()).isEqualTo(prefix + "-050");
    assertThat(own.get(0).occurredAt()).isAfter(own.get(2).occurredAt());
    assertThat(own.get(49).eventId()).isEqualTo(prefix + "-002");
    assertThat(own).extracting("message").doesNotContain("other");
    assertThat(notificationInbox.findLatestByRecipient(other))
        .extracting("message")
        .containsExactly("other");
    assertThat(notificationInbox.findLatestByRecipient(UUID.randomUUID())).isEmpty();
  }

  private void fixtureInboxItem(
      UUID planId, UUID user, String eventId, java.time.Instant occurred, String message) {
    var timestamp = java.sql.Timestamp.from(occurred);
    jdbc.update(
        "insert into notification_outbox (event_id, season_plan_id, "
            + "event_type, recipients, channels, message, occurred_at) "
            + "values (?, ?, 'TEST', '[]'::jsonb, '[\"IN_APP\"]'::jsonb, ?, "
            + "?)",
        eventId,
        planId,
        message,
        timestamp);
    jdbc.update(
        "insert into notification_user_deliveries (event_id, "
            + "recipient, channel, next_attempt_at, expires_at) values (?, "
            + "?, 'IN_APP', ?, ?)",
        eventId,
        user,
        timestamp,
        timestamp);
    notificationGateway.deliver(
        new NotificationOutbox.Event(
            eventId,
            planId,
            "TEST",
            java.util.Set.of(user.toString()),
            java.util.Set.of(NotificationOutbox.Channel.IN_APP),
            message,
            occurred),
        user,
        NotificationOutbox.Channel.IN_APP);
  }

  @Autowired private JdbcNotificationDeliveryWorker deliveryWorker;

  @Test
  void postCommitDeliveryFailureDoesNotUndoDecisionAndRetriesOnlyFailedChannel() {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    deliveryWorker.deliverPending();
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, plan.id()))
        .isEqualTo("VERIFIED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_inbox i join "
                    + "notification_outbox o on o.event_id = i.event_id where "
                    + "o.season_plan_id = ? and o.event_type = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select attempts from notification_user_deliveries d join "
                    + "notification_outbox o on o.event_id = d.event_id where "
                    + "o.season_plan_id = ? and o.event_type = "
                    + "'SEASON_PLAN_VERIFIED' and d.channel = 'EMAIL'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select status from notification_user_deliveries d join "
                    + "notification_outbox o on o.event_id = d.event_id where "
                    + "o.season_plan_id = ? and o.event_type = "
                    + "'SEASON_PLAN_VERIFIED' and d.channel = 'IN_APP'",
                String.class,
                plan.id()))
        .isEqualTo("DELIVERED");
    deliveryWorker.deliverPending();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_inbox i join "
                    + "notification_outbox o on o.event_id = i.event_id where "
                    + "o.season_plan_id = ? and o.event_type = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
    String eventId =
        jdbc.queryForObject(
            "select event_id from notification_outbox where season_plan_id "
                + "= ? and event_type = 'SEASON_PLAN_VERIFIED'",
            String.class,
            plan.id());
    var duplicate =
        new com.seasonplan.notification.api.NotificationOutbox.Event(
            eventId,
            plan.id(),
            "SEASON_PLAN_VERIFIED",
            java.util.Set.of(planner.toString()),
            java.util.Set.of(com.seasonplan.notification.api.NotificationOutbox.Channel.IN_APP),
            "",
            jdbc.queryForObject(
                    "select occurred_at from notification_outbox where event_id = ?",
                    java.sql.Timestamp.class,
                    eventId)
                .toInstant());
    new JdbcNotificationDeliveryGateway(jdbc, null)
        .deliver(
            duplicate, planner, com.seasonplan.notification.api.NotificationOutbox.Channel.IN_APP);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_inbox where event_id = ?",
                Integer.class,
                eventId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("TC-13-7: reversing just the interval cannot create another draft")
  void reversedWindowCannotPersistAnotherPlanOrCreationAudit() {
    var draft = uniquePlanDraft();
    var actor = UUID.randomUUID().toString();
    var saved = seasonPlanService.createDraft(draft, ActorRole.FAIRY_PLANNER, actor);
    assertThat(seasonPlanService.get(saved.id()).timeWindows()).isEqualTo(draft.timeWindows());
    var start = draft.timeWindows().get(0).start();
    draft.setTimeWindows(List.of(new TimeWindow(start, start.minusMinutes(1))));
    assertThatThrownBy(() -> seasonPlanService.createDraft(draft, ActorRole.FAIRY_PLANNER, actor))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            e -> assertThat(e.fieldErrors()).containsOnlyKeys("timeWindows"));
    assertThat(
            jdbc.queryForList("select id from season_plans where created_by=?", UUID.class, actor))
        .containsExactly(saved.id());
    assertThat(
            jdbc.queryForList(
                "select season_plan_id from audit_log_entries where actor_id=?", UUID.class, actor))
        .containsExactly(saved.id());
  }

  @SpyBean private NaturalCalendarClient calendar;

  @Test
  @DisplayName("TC-20-1/3/4: rejection and recovery with unchanged input and a local calendar")
  void unavailableCalendarBlocksSubmissionUntilTheSameWindowIsAccepted() {
    assertThat(calendar)
        .isInstanceOf(
            com.seasonplan.reference.adapter.out.fake.AllowingNaturalCalendarClient.class);
    var plan = seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner");
    var scope = org.mockito.ArgumentCaptor.forClass(CalendarRequest.class);
    org.mockito.Mockito.verify(calendar).assess(scope.capture());
    var request = scope.getValue();
    assertThat(request.timeWindows()).isEqualTo(plan.timeWindows());
    var initial = calendar.assess(request);
    assertThat(initial.findings()).isEmpty();
    assertThat(calendar.assess(request)).isEqualTo(initial);
    var before = auditRepository.entriesFor(plan.id());
    var unavailable =
        new NaturalCalendarValidation.Assessment(List.of("calendar unavailable"), null);
    org.mockito.Mockito.doReturn(unavailable).doCallRealMethod().when(calendar).assess(request);
    assertThatThrownBy(
            () ->
                seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner"))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            e -> assertThat(e.fieldErrors()).containsOnlyKeys("naturalCalendar"));
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(seasonPlanService.get(plan.id()).timeWindows()).isEqualTo(plan.timeWindows());
    assertThat(auditRepository.entriesFor(plan.id())).isEqualTo(before);
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var restored = seasonPlanService.get(plan.id());
    assertThat(restored.status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
    assertThat(restored.timeWindows()).isEqualTo(plan.timeWindows());
    assertThat(auditRepository.entriesFor(plan.id()))
        .extracting(entry -> entry.action().name())
        .containsExactlyInAnyOrder("SEASON_PLAN_CREATED", "SEASON_PLAN_SUBMITTED");
    org.mockito.Mockito.verify(calendar, org.mockito.Mockito.times(5)).assess(request);
  }

  @Test
  @DisplayName(
      "TC-02-6: only the chief with valid CSRF and a confirmed current reserve may approve")
  void verifiedPlanAndAuditSurviveEachDeniedApproval() throws Exception {
    var planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    var chief = insertNotificationUser(ActorRole.CHIEF_GUARDIAN, true);
    var id =
        seasonPlanService
            .createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString())
            .id();
    seasonPlanService.submitForApproval(id, ActorRole.FAIRY_PLANNER, planner.toString());
    var pending = pollenService.requestReservation(id, 10, ActorRole.POLLEN_GUARDIAN, "pollen");
    seasonPlanService.verify(id, ActorRole.CHIEF_GUARDIAN, chief.toString());
    var before = auditRepository.entriesFor(id);
    var session = sessionUser(chief, ActorRole.CHIEF_GUARDIAN);
    mvc.perform(approval(id).with(session).with(csrf()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors.pollenReservation").isNotEmpty());
    assertThat(pollenService.get(pending.id()).status()).isEqualTo(PollenReservationStatus.PENDING);
    assertUnchanged(id, SeasonPlanStatus.VERIFIED, before);
    pollenService.confirmReservation(pending.id(), 10, "ok", ActorRole.POLLEN_GUARDIAN, "pollen");
    final var funded = auditRepository.entriesFor(id);
    final var notifications = outboxSnapshot(id);
    org.mockito.Mockito.clearInvocations(pollenTree);
    mvc.perform(get("/season-plans/{id}/review-history", id))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$[0]").doesNotExist());
    mvc.perform(get("/audit-log").param("seasonPlanId", id.toString()))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.items").doesNotExist());
    for (var role : ActorRole.values()) {
      if (role != ActorRole.CHIEF_GUARDIAN) {
        var user = role == ActorRole.FAIRY_PLANNER ? planner : insertNotificationUser(role, true);
        mvc.perform(approval(id).with(sessionUser(user, role)).with(csrf()))
            .andExpect(status().isForbidden());
        assertUnchanged(id, SeasonPlanStatus.VERIFIED, funded);
      }
    }
    mvc.perform(approval(id).with(csrf())).andExpect(status().isUnauthorized());
    mvc.perform(approval(id)).andExpect(status().isForbidden());
    mvc.perform(approval(id).with(session)).andExpect(status().isForbidden());
    mvc.perform(approval(id).with(session).with(csrf().useInvalidToken()))
        .andExpect(status().isForbidden());
    assertUnchanged(id, SeasonPlanStatus.VERIFIED, funded);
    assertThat(outboxSnapshot(id)).isEqualTo(notifications);
    org.mockito.Mockito.verifyNoInteractions(pollenTree);
    mvc.perform(approval(id).with(session).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"))
        .andExpect(jsonPath("$.approvalConditions").isEmpty());
    var approved = seasonPlanService.get(id);
    assertThat(approved.status()).isEqualTo(SeasonPlanStatus.APPROVED);
    assertThat(approved.approvalConditions()).isEmpty();
    assertThat(auditRepository.entriesFor(id))
        .filteredOn(entry -> entry.action().name().equals("SEASON_PLAN_APPROVED"))
        .singleElement()
        .satisfies(
            entry -> {
              assertThat(entry.actorId()).isEqualTo(chief.toString());
              assertThat(
                      jdbc.queryForObject(
                          "select recipients::text from notification_outbox where season_plan_id=? "
                              + "and event_type='SEASON_PLAN_APPROVED' and event_id=?",
                          String.class,
                          id,
                          entry.id().toString()))
                  .contains(planner.toString());
            });
    assertThat(outboxSnapshot(id)).containsAll(notifications).hasSize(notifications.size() + 1);
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder approval(
      UUID id) {
    return post("/season-plans/{id}/approve", id)
        .contentType("application/json")
        .content("{\"comment\":\"ok\",\"conditions\":[]}");
  }

  private void assertUnchanged(UUID id, SeasonPlanStatus expected, List<AuditLogEntry> before) {
    assertThat(seasonPlanRepository.findById(id).orElseThrow().status()).isEqualTo(expected);
    assertThat(auditRepository.entriesFor(id)).isEqualTo(before);
  }

  @Test
  void invalidStaleAndUnauthorizedReviewCommandsLeaveNoEffects() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    assertThatThrownBy(
            () -> seasonPlanService.verify(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1"))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(
            () ->
                seasonPlanService.returnForRevision(
                    plan.id(), " ", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    assertThatThrownBy(
            () ->
                seasonPlanService.approve(
                    plan.id(), "stale", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, plan.id()))
        .isEqualTo("SUBMITTED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = ?",
                Integer.class,
                plan.id()))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type <> 'SEASON_PLAN_SUBMITTED'",
                Integer.class,
                plan.id()))
        .isZero();
  }

  @Test
  void auditFailureAfterInsertRollsBackReviewPlanAndAudit() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    var failure = new org.springframework.dao.DataAccessResourceFailureException("audit failed");
    org.mockito.Mockito.doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw failure;
            })
        .doCallRealMethod()
        .when(auditRepository)
        .append(any());
    assertThatThrownBy(
            () -> seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isSameAs(failure);
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, plan.id()))
        .isEqualTo("SUBMITTED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type <> 'SEASON_PLAN_SUBMITTED'",
                Integer.class,
                plan.id()))
        .isZero();
  }

  @SpyBean private JdbcSeasonPlanRepository planStore;

  @Test
  void planSaveFailureRollsBackReviewAndProducesNoAuditOrOutbox() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    JdbcSeasonPlanRepository target =
        org.springframework.test.util.AopTestUtils.getTargetObject(planStore);
    var failure = new org.springframework.dao.DataAccessResourceFailureException("plan failed");
    org.mockito.Mockito.doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw failure;
            })
        .doCallRealMethod()
        .when(target)
        .save(any());
    assertThatThrownBy(
            () -> seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isSameAs(failure);
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, plan.id()))
        .isEqualTo("SUBMITTED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type <> 'SEASON_PLAN_SUBMITTED'",
                Integer.class,
                plan.id()))
        .isZero();
  }

  @Autowired private org.springframework.transaction.PlatformTransactionManager transactionManager;
  @Autowired private com.fasterxml.jackson.databind.ObjectMapper objectMapper;

  @Test
  void deliveryRetriesExponentiallyAndExpiresAtTwentyFourHours() {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    // Poll a time window before the other fixtures can fill the worker's 100-row expiry batch.
    Instant occurred = Instant.parse("2000-01-01T00:00:00Z");
    String eventId = "test-delivery-retry:" + plan.id();
    var event =
        new NotificationOutbox.Event(
            eventId,
            plan.id(),
            "TEST",
            java.util.Set.of(planner.toString()),
            java.util.Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
            "Retry test",
            occurred);
    commandTransaction.execute(
        plan.id(),
        () -> {
          reviewOutbox.enqueue(event);
          return null;
        });
    NotificationDeliveryGateway failing =
        (e, recipient, channel) -> {
          throw new IllegalStateException("offline");
        };
    String emailDelivery =
        " from notification_user_deliveries where event_id = ? and channel = 'EMAIL'";
    pollAt(occurred, failing);
    Map<String, Object> first =
        jdbc.queryForMap("select attempts, next_attempt_at" + emailDelivery, eventId);
    assertThat(first.get("attempts")).isEqualTo(1);
    assertThat(((java.sql.Timestamp) first.get("next_attempt_at")).toInstant())
        .isEqualTo(occurred.plusSeconds(1));
    pollAt(occurred.plusSeconds(1), failing);
    Map<String, Object> second =
        jdbc.queryForMap("select attempts, next_attempt_at, expires_at" + emailDelivery, eventId);
    assertThat(second.get("attempts")).isEqualTo(2);
    assertThat(((java.sql.Timestamp) second.get("next_attempt_at")).toInstant())
        .isEqualTo(occurred.plusSeconds(3));
    var deadline = occurred.plusSeconds(86400);
    assertThat(((java.sql.Timestamp) second.get("expires_at")).toInstant()).isEqualTo(deadline);
    pollAt(deadline, failing);
    assertThat(jdbc.queryForObject("select status" + emailDelivery, String.class, eventId))
        .isEqualTo("EXPIRED");
  }

  @Test
  void duplicateEventIdCannotAddRecipientsOrChannels() {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    String eventId =
        jdbc.queryForObject(
            "select event_id from notification_outbox where season_plan_id "
                + "= ? and event_type = 'SEASON_PLAN_VERIFIED'",
            String.class,
            plan.id());
    var event =
        new com.seasonplan.notification.api.NotificationOutbox.Event(
            eventId,
            plan.id(),
            "forged",
            java.util.Set.of("other"),
            java.util.Set.of(com.seasonplan.notification.api.NotificationOutbox.Channel.EMAIL),
            "other",
            java.time.Instant.now());
    new org.springframework.transaction.support.TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> reviewOutbox.enqueue(event));
    deliveryWorker.deliverPending();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_user_deliveries where event_id = ?",
                Integer.class,
                eventId))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_recipient_resolutions where "
                    + "event_id = ? and intent = 'other'",
                Integer.class,
                eventId))
        .isZero();
  }

  @Test
  void committedReviewCreatesIndependentChannelDeliveryRecords() {
    UUID planner = insertNotificationUser(ActorRole.FAIRY_PLANNER, true);
    SeasonPlan plan =
        seasonPlanService.createDraft(
            uniquePlanDraft(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, planner.toString());
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    deliveryWorker.deliverPending();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_user_deliveries d join "
                    + "notification_outbox o on o.event_id = d.event_id where "
                    + "o.season_plan_id = ? and o.event_type = 'SEASON_PLAN_VERIFIED'",
                Integer.class,
                plan.id()))
        .isEqualTo(2);
  }

  @Test
  void checklistSaveSerializesWithConditionalApprovalAndCannotEraseIt() throws Exception {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    var reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    var condition =
        new com.seasonplan.season.domain.ApprovalCondition(
            "weather-evidence", "Weather", "Calibration", ActorRole.TALENT_COORDINATOR);
    var read = new java.util.concurrent.CountDownLatch(1);
    var release = new java.util.concurrent.CountDownLatch(1);
    var approvalStarted = new java.util.concurrent.CountDownLatch(1);
    var target =
        org.springframework.test.util.AopTestUtils.<JdbcSeasonPlanRepository>getTargetObject(
            planStore);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              if (Thread.currentThread().getName().equals("checklist-reader")) {
                read.countDown();
                if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                  throw new IllegalStateException("test gate timed out");
                }
              }
              return result;
            })
        .when(target)
        .findById(org.mockito.ArgumentMatchers.eq(plan.id()));
    var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      final var checklist =
          executor.submit(
              () -> {
                Thread.currentThread().setName("checklist-reader");
                seasonPlanService.completeItem(
                    plan.id(), "calendar-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator");
              });
      assertThat(read.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      var approval =
          executor.submit(
              () -> {
                approvalStarted.countDown();
                return seasonPlanService.approve(
                    plan.id(),
                    "conditional",
                    java.util.List.of(condition),
                    ActorRole.CHIEF_GUARDIAN,
                    "chief");
              });
      assertThat(approvalStarted.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      assertThatThrownBy(() -> approval.get(1, java.util.concurrent.TimeUnit.SECONDS))
          .isInstanceOf(java.util.concurrent.TimeoutException.class);
      release.countDown();
      checklist.get(5, java.util.concurrent.TimeUnit.SECONDS);
      assertThat(approval.get(5, java.util.concurrent.TimeUnit.SECONDS).status())
          .isEqualTo(SeasonPlanStatus.APPROVED);
      SeasonPlan saved = seasonPlanRepository.findById(plan.id()).orElseThrow();
      assertThat(saved.status()).isEqualTo(SeasonPlanStatus.APPROVED);
      assertThat(saved.approvalConditions()).containsExactly(condition);
      assertThat(saved.readinessChecklist())
          .anyMatch(item -> item.key().equals("calendar-reviewed") && item.complete());
      assertThat(
              jdbc.queryForObject(
                  "select count(*) from audit_log_entries where season_plan_id = "
                      + "? and action = 'SEASON_PLAN_APPROVED'",
                  Integer.class,
                  plan.id()))
          .isEqualTo(1);
      assertThat(
              jdbc.queryForObject(
                  "select count(*) from notification_outbox where season_plan_id "
                      + "= ? and event_type = 'SEASON_PLAN_APPROVED'",
                  Integer.class,
                  plan.id()))
          .isEqualTo(1);
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  void approvalConditionsPersistAndRollbackWithDecision() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    var reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    var condition =
        new com.seasonplan.season.domain.ApprovalCondition(
            "weather-evidence", "Weather", "Calibration", ActorRole.TALENT_COORDINATOR);
    var failure = new org.springframework.dao.DataAccessResourceFailureException("outbox failed");
    JdbcNotificationOutbox outboxTarget =
        org.springframework.test.util.AopTestUtils.getTargetObject(reviewOutbox);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw failure;
            })
        .doCallRealMethod()
        .when(outboxTarget)
        .enqueue(any());
    assertThatThrownBy(
            () ->
                seasonPlanService.approve(
                    plan.id(),
                    "conditional",
                    java.util.List.of(condition),
                    ActorRole.CHIEF_GUARDIAN,
                    "guardian-1"))
        .isSameAs(failure);
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.VERIFIED);
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().approvalConditions())
        .isEmpty();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_PLAN_APPROVED'",
                Integer.class,
                plan.id()))
        .isZero();
    seasonPlanService.approve(
        plan.id(),
        "conditional",
        java.util.List.of(condition),
        ActorRole.CHIEF_GUARDIAN,
        "guardian-1");
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().approvalConditions())
        .containsExactly(condition);
    seasonPlanService.completeItem(
        plan.id(), "weather-evidence", ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(seasonPlanService.calculateChecklist(plan.id())).containsKey("weather-evidence");
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void externalDecisionsNeverPersistReservationsAndAuditFailureCanBeRetried(boolean confirm) {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    PollenReservation reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    // Model a persistence failure directly: Spring translates generic IllegalStateException at
    // @Repository boundaries.
    var failure =
        new org.springframework.dao.DataAccessResourceFailureException("simulated audit failure");
    doThrow(failure).doCallRealMethod().when(auditRepository).append(any(AuditLogEntry.class));
    assertThatThrownBy(() -> decide(reservation.id(), confirm)).isSameAs(failure);
    assertThat(pollenTree.findById(reservation.id()).orElseThrow().status())
        .isEqualTo(confirm ? PollenReservationStatus.CONFIRMED : PollenReservationStatus.REJECTED);
    decide(reservation.id(), confirm);
    decide(reservation.id(), confirm);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from pollen_reservations where season_plan_id = ?",
                Integer.class,
                plan.id()))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action like 'POLLEN_RESERVATION_%'",
                Integer.class, plan.id()))
        .isEqualTo(1);
  }

  private void decide(UUID id, boolean confirm) {
    if (confirm) {
      pollenService.confirmReservation(id, 100, "decision", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    } else {
      pollenService.rejectReservation(id, "decision", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    }
  }

  @Test
  void lifecycleServicesPersistSeasonPlanAndAuditLogToPostgres() {
    SeasonPlan draft =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");

    assertThat(
            jdbc.queryForObject(
                "select count(*) from season_plans where id = ?", Integer.class, draft.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from season_plan_time_windows where season_plan_id = ?",
                Integer.class,
                draft.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from season_plan_target_territories where season_plan_id = ?",
                Integer.class,
                draft.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from readiness_checklist_items where season_plan_id = ?",
                Integer.class,
                draft.id()))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = ?",
                Integer.class,
                draft.id()))
        .isEqualTo(1);

    SeasonPlan submitted =
        seasonPlanService.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "planner-1");

    assertThat(submitted.status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, draft.id()))
        .isEqualTo("SUBMITTED");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = ?",
                Integer.class,
                draft.id()))
        .isEqualTo(2);
  }

  @Test
  void optionalTaskWorkContinuesDuringRitualReadyAndActiveCriticalIncident() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    PollenReservation reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    seasonPlanService.approve(plan.id(), "ok", ActorRole.CHIEF_GUARDIAN, "guardian-1");
    MagicTask base = SeasonPlanTestFixture.validTaskDraft();
    MagicTask optional =
        magicTaskService.createTask(
            plan.id(),
            new MagicTask(
                base.title(),
                base.description(),
                base.requiredTalent(),
                base.timeWindow(),
                com.seasonplan.work.domain.MagicTaskStatus.TODO,
                "WATER"),
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    jdbc.update("update season_plans set status = 'RITUAL_READY' where id = ?", plan.id());
    magicTaskService.updateTask(
        optional.id(),
        new MagicTask(
            base.title(),
            base.description(),
            base.requiredTalent(),
            base.timeWindow(),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WATER"),
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    magicTaskService.assignFairy(
        optional.id(),
        "ready-worker",
        "WATER_KEEPER",
        base.requiredTalent(),
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    incidents.save(
        new com.seasonplan.response.domain.MagicIncident(
            UUID.randomUUID(),
            plan.id(),
            com.seasonplan.response.domain.MagicIncident.Type.CLIMATE,
            com.seasonplan.response.domain.MagicIncident.Severity.CRITICAL,
            com.seasonplan.response.domain.MagicIncident.Status.OPEN,
            "cause",
            "impact",
            "actor",
            java.time.Instant.now()));
    magicTaskService.assignFairy(
        optional.id(),
        "water-worker",
        "WATER_KEEPER",
        base.requiredTalent(),
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    magicTaskService.updateTask(
        optional.id(),
        new MagicTask(
            base.title(),
            base.description(),
            base.requiredTalent(),
            base.timeWindow(),
            com.seasonplan.work.domain.MagicTaskStatus.COMPLETED,
            "WATER"),
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    assertThat(magicTaskService.get(optional.id()).status())
        .isEqualTo(com.seasonplan.work.domain.MagicTaskStatus.COMPLETED);
    assertThatThrownBy(
            () ->
                magicTaskService.updateTask(
                    optional.id(), base, ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    jdbc.update("update season_plans set status = 'COMPLETED' where id = ?", plan.id());
    assertThatThrownBy(
            () ->
                magicTaskService.assignFairy(
                    optional.id(),
                    "another",
                    "WATER_KEEPER",
                    base.requiredTalent(),
                    AssignmentStatus.CONFIRMED,
                    ActorRole.TALENT_COORDINATOR,
                    "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    jdbc.update("update season_plans set status = 'ARCHIVED' where id = ?", plan.id());
    assertThatThrownBy(
            () ->
                magicTaskService.updateTask(
                    optional.id(), base, ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
  }

  @Autowired private com.seasonplan.response.application.port.MagicIncidentRepository incidents;
  @Autowired private com.seasonplan.ritual.application.port.RitualSessionRepository rituals;
  @Autowired private com.seasonplan.monitoring.application.port.ClimateMetricRepository metrics;

  @Autowired
  private com.seasonplan.response.application.port.CorrectionActionRepository corrections;

  @Autowired private com.seasonplan.ritual.application.RitualService ritualService;
  @Autowired private com.seasonplan.monitoring.application.MonitoringService monitoring;

  @Test
  @DisplayName("TC-04-6 UC-3: one unconfirmed lead prevents marking the plan ready")
  void proposedLeadCannotMoveAnApprovedSeasonToReady() {
    UUID id = approvedSchedulingPlan().id();
    var lead = prepareRitual(id, AssignmentStatus.PROPOSED);
    var before = auditRepository.entriesFor(id);
    assertThatThrownBy(
            () ->
                seasonPlanService.markRitualReady(id, ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            e ->
                assertThat(e.fieldErrors())
                    .containsOnlyKeys("assignment:" + lead, "role:RITUAL_LEAD"));
    assertUnchanged(id, SeasonPlanStatus.APPROVED, before);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from season_readiness_evidence where season_plan_id=?",
                Integer.class,
                id))
        .isZero();
  }

  @Test
  @DisplayName("TC-04-6 UC-4: launch rechecks the checklist even for a RITUAL_READY plan")
  void incompleteChecklistBlocksLaunchBeforeSessionCreation() {
    UUID id = approvedSchedulingPlan().id();
    prepareRitual(id, AssignmentStatus.CONFIRMED);
    seasonPlanService.markRitualReady(id, ActorRole.TALENT_COORDINATOR, "coordinator");
    var before = auditRepository.entriesFor(id);
    // Set up the missing prerequisite; there is no public command to uncheck an item.
    assertThat(
            jdbc.update(
                "update readiness_checklist_items set complete=false, completed_at=null, "
                    + "completed_by=null where season_plan_id=? and item_key='roles-reviewed' "
                    + "and complete",
                id))
        .isOne();
    assertUnchanged(id, SeasonPlanStatus.RITUAL_READY, before);
    assertThatThrownBy(() -> ritualService.start(id, ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            e ->
                assertThat(e.fieldErrors().get("readiness"))
                    .singleElement()
                    .asString()
                    .contains("readinessChecklist"));
    assertUnchanged(id, SeasonPlanStatus.RITUAL_READY, before);
    assertThat(rituals.forPlan(id)).isEmpty();
  }

  private UUID prepareRitual(UUID id, AssignmentStatus leadStatus) {
    var base = SeasonPlanTestFixture.validTaskDraft();
    var coordinator = ActorRole.TALENT_COORDINATOR;
    UUID lead = null;
    for (var category : List.of("WEATHER", "POLLEN")) {
      var task =
          magicTaskService.createTask(
              id,
              new MagicTask(
                  base.title(),
                  base.description(),
                  base.requiredTalent(),
                  base.timeWindow(),
                  MagicTaskStatus.READY,
                  category),
              coordinator,
              "coordinator");
      boolean isLead = category.equals("WEATHER");
      if (isLead) {
        lead = task.id();
      }
      magicTaskService.assignFairy(
          task.id(),
          UUID.randomUUID().toString(),
          isLead ? "RITUAL_LEAD" : "WEATHER_WEAVER",
          base.requiredTalent(),
          isLead ? leadStatus : AssignmentStatus.CONFIRMED,
          coordinator,
          "coordinator");
    }
    seasonPlanService.completeItem(id, "calendar-reviewed", coordinator, "coordinator");
    seasonPlanService.completeItem(id, "roles-reviewed", coordinator, "coordinator");
    return lead;
  }

  @Autowired private MetricHistoryQueries metricHistory;

  @ParameterizedTest(name = "TC-21-2: filtered history with {0} SQL control rows")
  @ValueSource(ints = {100, 1000, 5000, 20000})
  @Transactional
  void metricHistoryUsesHalfOpenBoundsAcrossPagesAtEachReadVolume(int size) {
    var id =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner").id();
    String insert =
        """
        insert into climate_metrics(id,season_plan_id,metric_key,metric_value,unit,source,
            source_event_id,target_value,tolerance,measured_at,canonical)
        select gen_random_uuid(),?,'temperature',17 + n * 0.00001,'CELSIUS',?,n::text,
            17.5,2,timestamptz '2030-03-01 09:00Z' + n * interval '1 second',true
        from generate_series(0,?) n
        """;
    assertThat(jdbc.update(insert, id, "history-" + id, size - 1)).isEqualTo(size);
    var start = Instant.parse("2030-03-01T09:00:00Z");
    // Exclude the first and last reading. The upper endpoint itself must not reappear.
    var filter =
        new MetricHistoryQueries.Filter(
            com.seasonplan.reference.api.MetricDefinition.TEMPERATURE,
            null,
            start.plusSeconds(1),
            start.plusSeconds(size - 1));
    int count = size - 2;
    for (int offset = 0; offset < count; offset += 100) {
      var page = metricHistory.history(id, filter, new QueryPage.Request(100, offset));
      assertThat(page.hasMore()).isEqualTo(offset + 100 < count);
      assertThat(page.items()).hasSize(Math.min(100, count - offset));
      for (int index = 0; index < page.items().size(); index++) {
        var metric = page.items().get(index).metric();
        int expected = count - offset - index;
        assertThat(metric.sourceEventId()).isEqualTo(Integer.toString(expected));
        assertThat(metric.value()).isEqualByComparingTo(BigDecimal.valueOf(1700000L + expected, 5));
        assertThat(metric.observedAt()).isEqualTo(start.plusSeconds(expected));
      }
    }
  }

  @ParameterizedTest(name = "TC-21-2 / TC-18-5: {0} application imports and paged reread")
  @ValueSource(ints = {100, 1000})
  void metricVolumePreservesHistoryOrderValuesAndEarlierAuditSeals(int size) {
    UUID id =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner").id();
    jdbc.update("update season_plans set status='ACTIVE' where id=?", id);
    String originalAudit =
        "select * from audit_log_entries where season_plan_id=? and action='SEASON_PLAN_CREATED'";
    var before = jdbc.queryForMap(originalAudit, id);
    assertThat(before.get("payload_hash")).isNotNull();
    Instant start = Instant.parse("2030-03-01T09:00:00Z");
    var inputs =
        java.util.stream.IntStream.range(0, size)
            .mapToObj(
                index ->
                    new Measurement(
                        "volume-" + id,
                        "event-" + index,
                        "temperature",
                        "CELSIUS",
                        BigDecimal.valueOf(17000L + index % 100, 3),
                        start.plusSeconds(index)))
            .toList();
    var stored = monitoring.importMetrics(id, inputs, ActorRole.CLIMATE_BALANCER, "balancer");
    assertThat(stored).hasSize(size).extracting(metric -> metric.id()).doesNotHaveDuplicates();
    var filter =
        new MetricHistoryQueries.Filter(
            com.seasonplan.reference.api.MetricDefinition.TEMPERATURE,
            null,
            start,
            start.plusSeconds(size));
    for (int offset = 0; offset < size; offset += 100) {
      var page = metricHistory.history(id, filter, new QueryPage.Request(100, offset));
      assertThat(page.items()).hasSize(100);
      assertThat(page.hasMore()).isEqualTo(offset + 100 < size);
      for (int position = 0; position < page.items().size(); position++) {
        int index = size - 1 - offset - position;
        var expected = inputs.get(index);
        var actual = page.items().get(position).metric();
        assertThat(actual.id()).isEqualTo(stored.get(index).id());
        assertThat(actual.seasonPlanId()).isEqualTo(id);
        assertThat(actual.source()).isEqualTo(expected.source());
        assertThat(actual.sourceEventId()).isEqualTo(expected.eventId());
        assertThat(actual.observedAt()).isEqualTo(expected.observedAt());
        assertThat(actual.value()).isEqualByComparingTo(expected.value());
      }
    }
    assertThat(jdbc.queryForMap(originalAudit, id)).isEqualTo(before);
    assertThat(
            jdbc.queryForList(
                "select object_id from audit_log_entries where season_plan_id=? "
                    + "and action='CLIMATE_METRIC_RECORDED'",
                String.class,
                id))
        .containsExactlyInAnyOrderElementsOf(stored.stream().map(m -> m.id().toString()).toList());
    assertThat(incidents.forPlan(id)).isEmpty();
    assertThat(corrections.forPlan(id)).isEmpty();
  }

  @Test
  void configuredReadinessRitualAndCriticalMonitoringRunEndToEndAgainstPostgres() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    assertThat(plan.executionRules()).isNotNull();
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    PollenReservation reservation =
        pollenService.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    seasonPlanService.approve(plan.id(), "ok", ActorRole.CHIEF_GUARDIAN, "guardian-1");
    MagicTask base = SeasonPlanTestFixture.validTaskDraft();
    String[] categories = {"WEATHER", "POLLEN"};
    String[] roles = {"RITUAL_LEAD", "WEATHER_WEAVER"};
    for (int i = 0; i < categories.length; i++) {
      MagicTask task =
          magicTaskService.createTask(
              plan.id(),
              new MagicTask(
                  base.title(),
                  base.description(),
                  base.requiredTalent(),
                  base.timeWindow(),
                  com.seasonplan.work.domain.MagicTaskStatus.READY,
                  categories[i]),
              ActorRole.TALENT_COORDINATOR,
              "coordinator");
      var assignment =
          magicTaskService.assignFairy(
              task.id(),
              "ritual-fairy-" + i,
              roles[i],
              base.requiredTalent(),
              AssignmentStatus.CONFIRMED,
              ActorRole.TALENT_COORDINATOR,
              "coordinator");
      assertThat(assignment.confirmedAt()).isNotNull();
      magicTaskService.updateTask(
          task.id(),
          new MagicTask(
              task.title(),
              task.description(),
              task.requiredTalent(),
              task.timeWindow(),
              com.seasonplan.work.domain.MagicTaskStatus.READY,
              categories[i]),
          ActorRole.TALENT_COORDINATOR,
          "coordinator");
    }
    final MagicTask optional =
        magicTaskService.createTask(
            plan.id(),
            new MagicTask(
                base.title(),
                base.description(),
                base.requiredTalent(),
                base.timeWindow(),
                com.seasonplan.work.domain.MagicTaskStatus.TODO,
                "WATER"),
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    seasonPlanService.completeItem(
        plan.id(), "calendar-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator");
    seasonPlanService.completeItem(
        plan.id(), "roles-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator");
    magicTaskService.assignFairy(
        optional.id(),
        "preparation-worker",
        "WATER_KEEPER",
        base.requiredTalent(),
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    assertThatThrownBy(
            () ->
                seasonPlanService.markRitualReady(
                    plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    assertThat(seasonPlanService.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.APPROVED);
    magicTaskService.updateTask(
        optional.id(),
        new MagicTask(
            base.title(),
            base.description(),
            base.requiredTalent(),
            base.timeWindow(),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "WATER"),
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    seasonPlanService.markRitualReady(plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    var session = ritualService.start(plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    ritualService.recordEvent(
        session.id(), "LAUNCH_VALIDATED", "ok", ActorRole.TALENT_COORDINATOR, "coordinator");
    var finished =
        ritualService.finish(session.id(), null, null, ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(finished.result())
        .isEqualTo(com.seasonplan.ritual.domain.RitualSession.Result.SUCCESS);
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    var stored = rituals.find(session.id()).orElseThrow();
    assertThat(stored.participants())
        .hasSize(3)
        .allMatch(participant -> participant.confirmedAt() != null);
    assertThat(stored.events())
        .extracting(com.seasonplan.ritual.domain.RitualSession.Event::type)
        .containsExactly("LAUNCH_VALIDATED");
    String importId = UUID.randomUUID().toString();
    var measurement =
        new com.seasonplan.monitoring.application.MonitoringService.Measurement(
            "integration-sensor",
            importId,
            "temperature",
            "CELSIUS",
            new java.math.BigDecimal("22"),
            java.time.Instant.now());
    var recorded =
        monitoring.record(plan.id(), measurement, ActorRole.CLIMATE_BALANCER, "balancer");
    assertThat(recorded.critical()).isTrue();
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().status().name())
        .isEqualTo("ACTIVE");
    assertThat(metrics.byImportKey("integration-sensor", importId)).isPresent();
    assertThat(incidents.forPlan(plan.id()))
        .hasSize(1)
        .allMatch(com.seasonplan.response.domain.MagicIncident::critical);
    assertThat(corrections.forPlan(plan.id())).hasSize(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type = 'CRITICAL_METRIC'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
    assertThat(magicTaskService.get(optional.id()).status())
        .isEqualTo(com.seasonplan.work.domain.MagicTaskStatus.READY);
    magicTaskService.assignFairy(
        optional.id(),
        "optional-worker",
        "WATER_KEEPER",
        base.requiredTalent(),
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    magicTaskService.updateTask(
        optional.id(),
        new MagicTask(
            base.title(),
            base.description(),
            base.requiredTalent(),
            base.timeWindow(),
            com.seasonplan.work.domain.MagicTaskStatus.READY,
            "POLLEN"),
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    assertThat(magicTaskService.get(optional.id()).category()).isEqualTo("POLLEN");
    magicTaskService.updateTask(
        optional.id(),
        new MagicTask(
            base.title(),
            base.description(),
            base.requiredTalent(),
            base.timeWindow(),
            com.seasonplan.work.domain.MagicTaskStatus.COMPLETED,
            "WATER"),
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    assertThat(magicTaskService.get(optional.id()).status())
        .isEqualTo(com.seasonplan.work.domain.MagicTaskStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'EMERGENCY_OPERATION_AUTHORIZED'",
                Integer.class,
                plan.id()))
        .isZero();
  }

  @Test
  void pinnedRulesSurviveReloadAndDraftTargetChangesWithoutSnapshotMutation() {
    SeasonPlan draft =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    var original = draft.executionRules();
    SeasonPlan revised = uniquePlanDraft();
    revised.setTargetClimateMetrics(
        java.util.Map.of("temperature", 21.0, "humidity", 60.0, "pollen_density", 1.0));
    seasonPlanService.updateDraft(
        draft.id(), draft.editVersion(), revised, ActorRole.FAIRY_PLANNER, "planner-1");
    assertThat(seasonPlanRepository.findById(draft.id()).orElseThrow().executionRules())
        .isEqualTo(original);
    var freshProvider =
        new com.seasonplan.monitoring.application.PinnedMetricRuleProvider(
            new com.seasonplan.season.application.SeasonQueryService(seasonPlanRepository));
    assertThat(
            freshProvider
                .forMetric(draft.id(), com.seasonplan.reference.api.MetricDefinition.TEMPERATURE)
                .target())
        .isEqualByComparingTo("21");
    assertThat(
            freshProvider
                .forMetric(draft.id(), com.seasonplan.reference.api.MetricDefinition.TEMPERATURE)
                .tolerance())
        .isEqualByComparingTo("2");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update season_plans set execution_rules = '{}'::jsonb where id = ?",
                    draft.id()))
        .isInstanceOf(RuntimeException.class);
    assertThat(seasonPlanRepository.findById(draft.id()).orElseThrow().executionRules())
        .isEqualTo(original);
  }

  @Test
  void taskUpdateWaitsForTheSamePlanCommandLockUsedByReadiness() throws Exception {
    SeasonPlan draft =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    PollenReservation reservation =
        pollenService.requestReservation(draft.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlanService.verify(draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    seasonPlanService.approve(draft.id(), "ok", ActorRole.CHIEF_GUARDIAN, "guardian-1");
    MagicTask task =
        magicTaskService.createTask(
            draft.id(),
            SeasonPlanTestFixture.validTaskDraft(),
            ActorRole.TALENT_COORDINATOR,
            "coordinator-1");
    var held = new java.util.concurrent.CountDownLatch(1);
    var release = new java.util.concurrent.CountDownLatch(1);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      final var lock =
          pool.submit(
              () ->
                  commandTransaction.execute(
                      draft.id(),
                      () -> {
                        held.countDown();
                        try {
                          if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                            throw new IllegalStateException("timeout");
                          }
                        } catch (InterruptedException ex) {
                          Thread.currentThread().interrupt();
                          throw new IllegalStateException(ex);
                        }
                        return null;
                      }));
      assertThat(held.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      var update =
          pool.submit(
              () ->
                  magicTaskService.updateTask(
                      task.id(),
                      SeasonPlanTestFixture.validTaskDraft(),
                      ActorRole.TALENT_COORDINATOR,
                      "coordinator-1"));
      assertThatThrownBy(() -> update.get(300, java.util.concurrent.TimeUnit.MILLISECONDS))
          .isInstanceOf(java.util.concurrent.TimeoutException.class);
      release.countDown();
      lock.get(5, java.util.concurrent.TimeUnit.SECONDS);
      update.get(5, java.util.concurrent.TimeUnit.SECONDS);
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  void taskCreationRollsBackWhenAuditAppendFails() {
    SeasonPlan draft =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    PollenReservation reservation =
        pollenService.requestReservation(draft.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        reservation.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlanService.verify(draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    seasonPlanService.approve(draft.id(), "ok", ActorRole.CHIEF_GUARDIAN, "guardian-1");
    JdbcAuditLogRepository target =
        org.springframework.test.util.AopTestUtils.getTargetObject(auditRepository);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw new IllegalStateException("audit failed");
            })
        .when(target)
        .append(any());
    assertThatThrownBy(
            () ->
                magicTaskService.createTask(
                    draft.id(),
                    SeasonPlanTestFixture.validTaskDraft(),
                    ActorRole.TALENT_COORDINATOR,
                    "coordinator-1"))
        .hasMessageContaining("audit failed");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from magic_tasks where season_plan_id = ?",
                Integer.class,
                draft.id()))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'MAGIC_TASK_CREATED'",
                Integer.class,
                draft.id()))
        .isZero();
  }

  @Test
  void preparationDataIsPersistedAndLoadedFromPostgres() {
    SeasonPlan draft =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    PollenReservation reservation =
        pollenService.requestReservation(draft.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenService.confirmReservation(
        reservation.id(), 100, "within limit", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlanService.verify(draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    SeasonPlan approved =
        seasonPlanService.approve(draft.id(), "approved", ActorRole.CHIEF_GUARDIAN, "guardian-1");
    MagicTask base = SeasonPlanTestFixture.validTaskDraft();
    MagicTask task =
        magicTaskService.createTask(
            approved.id(),
            new MagicTask(
                base.title(),
                base.description(),
                base.requiredTalent(),
                base.timeWindow(),
                com.seasonplan.work.domain.MagicTaskStatus.READY,
                "WEATHER"),
            ActorRole.TALENT_COORDINATOR,
            "coordinator-1");
    magicTaskService.assignFairy(
        task.id(),
        "fairy-1",
        "RITUAL_LEAD",
        "SPRING_WEATHER",
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator-1");
    MagicTask pollenTask =
        magicTaskService.createTask(
            approved.id(),
            new MagicTask(
                base.title(),
                base.description(),
                base.requiredTalent(),
                base.timeWindow(),
                com.seasonplan.work.domain.MagicTaskStatus.READY,
                "POLLEN"),
            ActorRole.TALENT_COORDINATOR,
            "coordinator-1");
    magicTaskService.assignFairy(
        pollenTask.id(),
        "fairy-2",
        "WEATHER_WEAVER",
        "SPRING_WEATHER",
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator-1");
    for (MagicTask item : java.util.List.of(task, pollenTask)) {
      magicTaskService.updateTask(
          item.id(),
          new MagicTask(
              item.title(),
              item.description(),
              item.requiredTalent(),
              item.timeWindow(),
              com.seasonplan.work.domain.MagicTaskStatus.READY,
              item.category()),
          ActorRole.TALENT_COORDINATOR,
          "coordinator-1");
    }
    assertThat(seasonPlanRepository.findById(approved.id()).orElseThrow().executionRules())
        .isEqualTo(approved.executionRules());
    assertThat(magicTaskService.get(task.id()).category()).isEqualTo("WEATHER");
    assertThat(magicTaskService.assignmentsForTask(task.id()).get(0).confirmedAt()).isNotNull();
    seasonPlanService.completeItem(
        approved.id(), "calendar-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-1");
    seasonPlanService.completeItem(
        approved.id(), "roles-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-1");

    SeasonPlan ready =
        seasonPlanService.markRitualReady(
            approved.id(), ActorRole.TALENT_COORDINATOR, "coordinator-1");
    var captured =
        jdbc.queryForMap(
            "select * from season_readiness_evidence where season_plan_id=?", approved.id());
    assertThat(captured)
        .containsEntry("material_revision", approved.materialRevision())
        .containsEntry("actor_id", "coordinator-1");
    assertThat(captured.get("payload").toString())
        .contains("test-v1", "authoritativeFunding", "POLLEN", "WEATHER");
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "update season_readiness_evidence set actor_id='tampered' "
                        + "where season_plan_id=?",
                    approved.id()))
        .rootCause()
        .hasMessageContaining("material revision history is append-only");

    assertThat(ready.status()).isEqualTo(SeasonPlanStatus.RITUAL_READY);
    assertThat(pollenService.get(reservation.id()).status())
        .isEqualTo(PollenReservationStatus.CONFIRMED);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from pollen_reservations where season_plan_id = ?",
                Integer.class,
                approved.id()))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from magic_tasks where season_plan_id = ?",
                Integer.class,
                approved.id()))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from fairy_assignments where magic_task_id = ?",
                Integer.class,
                task.id()))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from readiness_checklist_items where "
                    + "season_plan_id = ? and complete = true",
                Integer.class,
                approved.id()))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject(
                "select status from season_plans where id = ?", String.class, approved.id()))
        .isEqualTo("RITUAL_READY");
  }

  @Test
  void completingChecklistItemsPreservesExistingCompletionMetadata() {
    SeasonPlan draft =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");

    seasonPlanService.completeItem(
        draft.id(), "calendar-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-1");
    Map<String, Object> firstCompletion = checklistRow(draft.id(), "calendar-reviewed");

    seasonPlanService.completeItem(
        draft.id(), "roles-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-2");
    Map<String, Object> afterUnrelatedCompletion = checklistRow(draft.id(), "calendar-reviewed");

    assertThat(afterUnrelatedCompletion.get("id")).isEqualTo(firstCompletion.get("id"));
    assertThat(afterUnrelatedCompletion.get("completed_by")).isEqualTo("coordinator-1");
    assertThat(afterUnrelatedCompletion.get("completed_at"))
        .isEqualTo(firstCompletion.get("completed_at"));
  }

  @Test
  void repositoryListsPersistedSeasonPlansForSelection() {
    SeasonPlan spring =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    SeasonPlan summerDraft = uniquePlanDraft();
    summerDraft.setSeasonType("SUMMER");
    SeasonPlan summer =
        seasonPlanService.createDraft(summerDraft, ActorRole.FAIRY_PLANNER, "planner-1");

    assertThat(seasonPlanRepository.findAll())
        .extracting(SeasonPlan::id)
        .contains(spring.id(), summer.id());
  }

  @Test
  void participantLockSerializesAssignmentsAcrossDifferentSeasons() throws Exception {
    SeasonPlan first = approvedSchedulingPlan();
    SeasonPlan second = approvedSchedulingPlan();
    MagicTask one =
        magicTaskService.createTask(
            first.id(),
            SeasonPlanTestFixture.validTaskDraft(),
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    MagicTask two =
        magicTaskService.createTask(
            second.id(),
            SeasonPlanTestFixture.validTaskDraft(),
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    String fairy = "concurrent-fairy-" + UUID.randomUUID();
    assertCommandWaitsForScope(
        "assignment:" + fairy,
        () ->
            magicTaskService.assignFairy(
                one.id(),
                fairy,
                "LEAD",
                one.requiredTalent(),
                AssignmentStatus.CONFIRMED,
                ActorRole.TALENT_COORDINATOR,
                "coordinator"));
    assertThatThrownBy(
            () ->
                magicTaskService.assignFairy(
                    two.id(),
                    fairy,
                    "LEAD",
                    two.requiredTalent(),
                    AssignmentStatus.CONFIRMED,
                    ActorRole.TALENT_COORDINATOR,
                    "coordinator"))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    assertThat(magicTaskService.assignmentsForTask(two.id())).isEmpty();
    MagicTask later =
        new MagicTask(
            one.title(),
            one.description(),
            one.requiredTalent(),
            new com.seasonplan.shared.domain.TimeWindow(
                one.timeWindow().end(), one.timeWindow().end().plusHours(1)),
            com.seasonplan.work.domain.MagicTaskStatus.READY);
    magicTaskService.updateTask(two.id(), later, ActorRole.TALENT_COORDINATOR, "coordinator");
    magicTaskService.assignFairy(
        two.id(),
        fairy,
        "LEAD",
        two.requiredTalent(),
        AssignmentStatus.CONFIRMED,
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    assertCommandWaitsForScope(
        "assignment:" + fairy,
        () ->
            magicTaskService.updateTask(
                two.id(), later, ActorRole.TALENT_COORDINATOR, "coordinator"));
  }

  @Test
  void reviewLocksTheCrossPlanConflictScope() throws Exception {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    assertCommandWaitsForScope(
        "season-windows",
        () -> seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1"));
  }

  private SeasonPlan approvedSchedulingPlan() {
    SeasonPlan plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    seasonPlanService.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner-1");
    var reservation =
        pollenService.requestReservation(plan.id(), 10, ActorRole.POLLEN_GUARDIAN, "pollen");
    pollenService.confirmReservation(
        reservation.id(), 10, "ok", ActorRole.POLLEN_GUARDIAN, "pollen");
    seasonPlanService.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    return seasonPlanService.approve(plan.id(), "ok", ActorRole.CHIEF_GUARDIAN, "chief");
  }

  private void assertCommandWaitsForScope(String scope, Runnable command) throws Exception {
    var acquired = new java.util.concurrent.CountDownLatch(1);
    var release = new java.util.concurrent.CountDownLatch(1);
    var started = new java.util.concurrent.CountDownLatch(1);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      final var holder =
          pool.submit(
              () -> {
                try (var connection = jdbc.getDataSource().getConnection()) {
                  connection.setAutoCommit(false);
                  try (var statement =
                      connection.prepareStatement(
                          "select pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                    statement.setString(1, scope);
                    statement.execute();
                  }
                  acquired.countDown();
                  if (!release.await(15, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IllegalStateException("scope lock timeout");
                  }
                  connection.commit();
                }
                return null;
              });
      assertThat(acquired.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      var attempt =
          pool.submit(
              () -> {
                started.countDown();
                command.run();
              });
      assertThat(started.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
      assertThatThrownBy(() -> attempt.get(500, java.util.concurrent.TimeUnit.MILLISECONDS))
          .isInstanceOf(java.util.concurrent.TimeoutException.class);
      release.countDown();
      holder.get(10, java.util.concurrent.TimeUnit.SECONDS);
      attempt.get(10, java.util.concurrent.TimeUnit.SECONDS);
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  void auditTruncationIsRejectedAtDatabaseBoundary() {
    var manager =
        new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource());
    new org.springframework.transaction.support.TransactionTemplate(manager)
        .execute(
            status -> {
              status.setRollbackOnly();
              assertThatThrownBy(() -> jdbc.execute("truncate audit_log_entries"))
                  .isInstanceOf(org.springframework.dao.DataAccessException.class);
              return null;
            });
  }

  @Test
  void criticalIncidentAndAuditRollBackTogether() {
    SeasonPlan plan = approvedSchedulingPlan();
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    JdbcAuditLogRepository target =
        org.springframework.test.util.AopTestUtils.getTargetObject(auditRepository);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              var entry = (AuditLogEntry) invocation.getArgument(0);
              if (entry.action().name().equals("SEASON_OPERATIONAL_DECISION")) {
                throw new IllegalStateException("critical condition audit failed");
              }
              return invocation.callRealMethod();
            })
        .when(target)
        .append(any());
    var response =
        new com.seasonplan.response.application.IncidentResponseService(
            new com.seasonplan.season.application.SeasonQueryService(seasonPlanRepository),
            new com.seasonplan.season.application.SeasonLifecycleService(
                seasonPlanRepository,
                commandTransaction,
                new com.seasonplan.audit.application.AuditLogService(
                    auditRepository, java.time.Clock.systemUTC()),
                java.time.Clock.systemUTC()),
            incidents,
            corrections,
            type -> com.seasonplan.response.domain.MagicIncident.Severity.CRITICAL,
            commandTransaction,
            reviewOutbox,
            new com.seasonplan.audit.application.AuditLogService(
                auditRepository, java.time.Clock.systemUTC()),
            java.time.Clock.systemUTC());
    assertThatThrownBy(
            () ->
                response.registerIncident(
                    plan.id(),
                    com.seasonplan.response.domain.MagicIncident.Type.CLIMATE,
                    "cause",
                    "effect",
                    ActorRole.MAGIC_ANOMALY_CONTROLLER,
                    "controller"))
        .hasMessage("critical condition audit failed");
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    assertThat(incidents.forPlan(plan.id())).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from audit_log_entries where season_plan_id = "
                    + "? and action = 'SEASON_OPERATIONAL_DECISION'",
                Integer.class,
                plan.id()))
        .isZero();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {
        "SEASON_OPERATIONAL_DECISION",
        "MAGIC_INCIDENT_REGISTERED",
        "CORRECTION_ACTION_CREATED",
        "CLIMATE_METRIC_RECORDED"
      })
  void criticalMetricResponseRollsBackOnAnyAuditFailureThenReplaysOnce(String failingAction) {
    SeasonPlan plan = approvedSchedulingPlan();
    jdbc.update("update season_plans set status = 'ACTIVE' where id = ?", plan.id());
    int previousAudit = auditRepository.entriesFor(plan.id()).size();
    int previousOutbox =
        jdbc.queryForObject(
            "select count(*) from notification_outbox where season_plan_id = ?",
            Integer.class,
            plan.id());
    var input =
        new com.seasonplan.monitoring.application.MonitoringService.Measurement(
            "sensor",
            UUID.randomUUID().toString(),
            "temperature",
            "CELSIUS",
            new java.math.BigDecimal("100"),
            java.time.Instant.now());
    JdbcAuditLogRepository target =
        org.springframework.test.util.AopTestUtils.getTargetObject(auditRepository);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              if (((AuditLogEntry) invocation.getArgument(0))
                  .action()
                  .name()
                  .equals(failingAction)) {
                throw new IllegalStateException("metric response audit failed");
              }
              return result;
            })
        .when(target)
        .append(any());
    assertThatThrownBy(
            () -> monitoring.record(plan.id(), input, ActorRole.CLIMATE_BALANCER, "balancer"))
        .hasMessage("metric response audit failed");
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    assertThat(metrics.forPlan(plan.id())).isEmpty();
    assertThat(incidents.forPlan(plan.id())).isEmpty();
    assertThat(corrections.forPlan(plan.id())).isEmpty();
    assertThat(auditRepository.entriesFor(plan.id())).hasSize(previousAudit);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id = ?",
                Integer.class,
                plan.id()))
        .isEqualTo(previousOutbox);
    org.mockito.Mockito.doCallRealMethod().when(target).append(any());
    var recorded = monitoring.record(plan.id(), input, ActorRole.CLIMATE_BALANCER, "balancer");
    var replay = monitoring.record(plan.id(), input, ActorRole.CLIMATE_BALANCER, "balancer");
    assertThat(replay.id()).isEqualTo(recorded.id());
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    assertThat(metrics.forPlan(plan.id())).hasSize(1);
    assertThat(incidents.forPlan(plan.id())).hasSize(1);
    assertThat(corrections.forPlan(plan.id())).hasSize(1);
    assertThat(corrections.forPlan(plan.id()).get(0).incidentId())
        .isEqualTo(incidents.forPlan(plan.id()).get(0).id());
    assertThat(auditRepository.entriesFor(plan.id())).hasSize(previousAudit + 4);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification_outbox where season_plan_id "
                    + "= ? and event_type = 'CRITICAL_METRIC'",
                Integer.class,
                plan.id()))
        .isEqualTo(1);
  }

  @Autowired private com.seasonplan.season.api.SeasonQueries seasonQueries;

  @Test
  void seasonQueriesReadCurrentPersistedStateWithoutExposingMutableChecklist() {
    var plan =
        seasonPlanService.createDraft(uniquePlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1");
    var before = seasonQueries.get(plan.id());
    assertThat(before.executionRules()).isEqualTo(plan.executionRules());
    assertThat(before.timeWindows()).isEqualTo(plan.timeWindows());
    assertThat(before.naturalPhenomenonParameters()).isEqualTo(plan.naturalPhenomenonParameters());
    assertThat(before.targetClimateMetrics()).isEqualTo(plan.targetClimateMetrics());
    seasonPlanService.completeItem(
        plan.id(), "calendar-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(before.readinessChecklist())
        .anyMatch(item -> item.key().equals("calendar-reviewed") && !item.complete());
    assertThat(seasonQueries.get(plan.id()).readinessChecklist())
        .anyMatch(item -> item.key().equals("calendar-reviewed") && item.complete());
    assertThat(seasonQueries.listPlans()).anyMatch(facts -> facts.id().equals(plan.id()));
    assertThatThrownBy(() -> before.readinessChecklist().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(seasonPlanRepository.findById(plan.id()).orElseThrow().readinessChecklist())
        .anyMatch(item -> item.key().equals("calendar-reviewed") && item.complete());
  }

  private SeasonPlan uniquePlanDraft() {
    SeasonPlan draft = SeasonPlanTestFixture.validPlanDraft("planner-1");
    draft.setTargetTerritories(java.util.List.of("territory-" + UUID.randomUUID()));
    return draft;
  }

  private Map<String, Object> checklistRow(UUID seasonPlanId, String itemKey) {
    return jdbc.queryForMap(
        """
        select id, completed_by, completed_at
          from readiness_checklist_items
         where season_plan_id = ? and item_key = ?
        """,
        seasonPlanId,
        itemKey);
  }
}
