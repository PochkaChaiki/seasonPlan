package com.seasonplan.lifecycle.infrastructure.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.lifecycle.service.SeasonPlanTestFixture;
import com.seasonplan.lifecycle.service.TestExecutionRules;
import com.seasonplan.season.adapter.out.persistence.JdbcApprovalEvidenceStore;
import com.seasonplan.season.adapter.out.persistence.JdbcCommandTransaction;
import com.seasonplan.season.adapter.out.persistence.JdbcSeasonPlanRepository;
import com.seasonplan.season.application.SeasonApprovalEvidenceService;
import com.seasonplan.season.application.SeasonCalendarEvidence;
import com.seasonplan.season.application.SeasonPlanService;
import com.seasonplan.season.application.SeasonQueryService;
import com.seasonplan.season.domain.ChecklistItem;
import com.seasonplan.season.domain.MaterialParameters;
import com.seasonplan.season.domain.MaterialRevisionStamp;
import com.seasonplan.season.domain.PlanningAcceptance;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.season.domain.SeasonWindowCandidate;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class MaterialRevisionPersistenceTest {
  @Container
  static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:14");

  static JdbcTemplate jdbc;
  static JdbcSeasonPlanRepository plans;
  static JdbcCommandTransaction commands;
  static final UUID LEGACY = UUID.randomUUID();

  @BeforeAll
  static void migrateLegacyDataThenUpgrade() throws Exception {
    var source =
        new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    jdbc = new JdbcTemplate(source);
    try (var connection = source.getConnection()) {
      var migration =
          new liquibase.Liquibase(
              "db/changelog/db.changelog-master.yaml",
              new liquibase.resource.ClassLoaderResourceAccessor(),
              new liquibase.database.jvm.JdbcConnection(connection));
      migration.update(17, new liquibase.Contexts(), new liquibase.LabelExpression());
      jdbc.update(
          "insert into "
              + "season_plans(id,season_type,status,"
              + "natural_phenomenon_parameters,target_climate_metrics,"
              + "created_by,updated_by,created_at,updated_at) values "
              + "(?,'SPRING','VERIFIED','{\"bloom\":\"early\"}'::jsonb,"
              + "'{\"temperature\":20}'::jsonb,'historic','historic',"
              + "'2000-01-01','2000-01-01')",
          LEGACY);
      jdbc.update(
          "insert into "
              + "season_plan_target_territories(id,season_plan_id,territory) "
              + "values (?,?,'north')",
          UUID.randomUUID(),
          LEGACY);
      jdbc.update(
          "insert into "
              + "season_plan_time_windows(id,season_plan_id,starts_at,ends_at) "
              + "values (?,?,'2000-01-01 09:00:00.123456','2000-01-01 "
              + "10:00:00')",
          UUID.randomUUID(),
          LEGACY);
      migration.update(new liquibase.Contexts(), new liquibase.LabelExpression());
    }
    plans = new JdbcSeasonPlanRepository(jdbc, new ObjectMapper().findAndRegisterModules());
    commands = new JdbcCommandTransaction(jdbc, new DataSourceTransactionManager(source));
  }

  @Test
  void upgradeLabelsOnlyCurrentLegacyDataWithoutInventingEarlierHistory() {
    var history = plans.materialHistory(LEGACY);
    assertThat(history).hasSize(1);
    var entry = history.get(0);
    assertThat(entry.stamp().number()).isZero();
    assertThat(entry.stamp().reason()).isEqualTo(MaterialRevisionStamp.Reason.LEGACY_BASELINE);
    assertThat(entry.stamp().actorId()).isEqualTo("system:migration");
    assertThat(entry.stamp().capturedAt()).isAfter(Instant.parse("2020-01-01T00:00:00Z"));
    assertThat(entry.executionRules()).isNull();
    assertThat(entry.material().targetTerritories()).containsExactly("north");
    assertThat(plans.findById(LEGACY).orElseThrow().materialRevision()).isZero();
  }

  @Test
  void reloadNoOpsEditsReturnResubmitAndRejectedRewritesPreserveHistory() {
    var plan = draft();
    commands.create(() -> plans.save(plan));
    final var original = plans.materialHistory(plan.id()).get(0);
    var loaded = plans.findById(plan.id()).orElseThrow();
    var same = draft();
    var territories = new ArrayList<>(loaded.targetTerritories());
    Collections.reverse(territories);
    same.setTargetTerritories(territories);
    var windows = new ArrayList<>(loaded.timeWindows());
    Collections.reverse(windows);
    same.setTimeWindows(windows);
    loaded.updateDraftFieldsFrom(same, "editor", Instant.now());
    commands.execute(plan.id(), () -> plans.save(loaded));
    assertThat(plans.materialHistory(plan.id())).containsExactly(original);
    var edit = plans.findById(plan.id()).orElseThrow();
    var changed = draft();
    changed.setNaturalPhenomenonParameters(Map.of("bloom", "late"));
    edit.updateDraftFieldsFrom(changed, "editor", Instant.now());
    commands.execute(plan.id(), () -> plans.save(edit));
    final var second = plans.materialHistory(plan.id()).get(1);
    var state = plans.findById(plan.id()).orElseThrow();
    state.submit("editor", Instant.now());
    state.verify("chief", Instant.now());
    state.returnForRevision("revise", "chief", Instant.now());
    commands.execute(plan.id(), () -> plans.save(state));
    assertThat(plans.materialHistory(plan.id())).containsExactly(original, second);
    assertThat(new SeasonQueryService(plans).get(plan.id()).materialRevision()).isEqualTo(2);
    assertThat(new SeasonQueryService(plans).materialHistory(plan.id()))
        .containsExactly(original, second);
    var again = draft();
    var targets = new HashMap<>(again.targetClimateMetrics());
    targets.put("temperature", 18.0);
    again.setTargetClimateMetrics(targets);
    state.updateDraftFieldsFrom(again, "editor2", Instant.now());
    state.submit("editor2", Instant.now());
    commands.execute(plan.id(), () -> plans.save(state));
    var third = plans.materialHistory(plan.id()).get(2);
    assertThat(third.stamp().number()).isEqualTo(3);
    assertThat(second.executionRules()).isEqualTo(original.executionRules());
    var accidental = plans.findById(plan.id()).orElseThrow();
    accidental.setTargetClimateMetrics(Map.of("temperature", 99.0));
    assertThatThrownBy(() -> commands.execute(plan.id(), () -> plans.save(accidental)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(plans.materialHistory(plan.id())).containsExactly(original, second, third);
    assertThat(plans.findById(plan.id()).orElseThrow().targetClimateMetrics())
        .containsEntry("temperature", 18.0);
  }

  @Test
  void failureAfterSnapshotSaveRollsBackRevisionAndHistoryAndCreateAuditFailureLeavesNothing() {
    var plan = draft();
    commands.create(() -> plans.save(plan));
    assertThatThrownBy(
            () ->
                commands.execute(
                    plan.id(),
                    () -> {
                      var loaded = plans.findById(plan.id()).orElseThrow();
                      var changed = draft();
                      changed.setNaturalPhenomenonParameters(Map.of("bloom", "late"));
                      loaded.updateDraftFieldsFrom(changed, "editor", Instant.now());
                      plans.save(loaded);
                      throw new IllegalStateException("after snapshot");
                    }))
        .hasMessage("after snapshot");
    assertThat(plans.materialHistory(plan.id())).hasSize(1);
    assertThat(plans.findById(plan.id()).orElseThrow().materialRevision()).isEqualTo(1);
    var audit = mock(com.seasonplan.audit.api.AuditTrail.class);
    when(audit.append(any(), any(), any(), any()))
        .thenThrow(new IllegalStateException("audit failed"));
    var owner =
        new SeasonPlanService(
            plans,
            null,
            audit,
            commands,
            event -> {},
            input -> List.of(),
            Clock.systemUTC(),
            TestExecutionRules::snapshot,
            id -> List.of(),
            new com.seasonplan.season.adapter.out.fake.EducationalSeasonWindowConflictPolicy(),
            null,
            null,
            true,
            false);
    int before =
        jdbc.queryForObject("select count(*) from season_plan_material_revisions", Integer.class);
    int rows = jdbc.queryForObject("select count(*) from season_plans", Integer.class);
    assertThatThrownBy(
            () ->
                owner.createDraft(
                    SeasonPlanTestFixture.validPlanDraft("creator"),
                    ActorRole.FAIRY_PLANNER,
                    "creator"))
        .hasMessage("audit failed");
    assertThat(
            jdbc.queryForObject(
                "select count(*) from season_plan_material_revisions", Integer.class))
        .isEqualTo(before);
    assertThat(jdbc.queryForObject("select count(*) from season_plans", Integer.class))
        .isEqualTo(rows);
  }

  @Test
  void exactFractionalWindowsSurviveRoundedProjectionAndRealTamperingIsRejected() {
    var plan = draft();
    var exact =
        new com.seasonplan.shared.domain.TimeWindow(
            LocalDateTime.parse("2026-03-01T09:00:00.123456789"),
            LocalDateTime.parse("2026-03-01T12:00:00.999999789"));
    plan.setTimeWindows(List.of(exact));
    commands.create(() -> plans.save(plan));
    final var history = plans.materialHistory(plan.id());
    var loaded = plans.findById(plan.id()).orElseThrow();
    assertThat(loaded.timeWindows()).containsExactly(exact);
    loaded.completeReadinessChecklistItem("manual", "coordinator", Instant.now());
    commands.execute(plan.id(), () -> plans.save(loaded));
    loaded.updateDraftFieldsFrom(plan, "editor", Instant.now());
    commands.execute(plan.id(), () -> plans.save(loaded));
    assertThat(plans.materialHistory(plan.id())).isEqualTo(history);
    assertThat(loaded.materialRevision()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                    "select ends_at from season_plan_time_windows where season_plan_id = ?",
                    java.sql.Timestamp.class,
                    plan.id())
                .toLocalDateTime())
        .isEqualTo(LocalDateTime.parse("2026-03-01T12:00:01"));
    jdbc.update(
        "update season_plan_time_windows set starts_at = starts_at + "
            + "interval '1 second' where season_plan_id = ?",
        plan.id());
    assertThatThrownBy(() -> plans.findById(plan.id()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("window projection");
  }

  @Test
  void calendarReceiptBindsApprovedMaterialAndRenewsWithoutChangingPersistedEvidence()
      throws Exception {
    var now = Instant.parse("2026-02-01T10:00:00Z");
    var clock = Clock.fixed(now, ZoneOffset.UTC);
    var json = new ObjectMapper().findAndRegisterModules();
    var evidenceStore =
        new com.seasonplan.reference.adapter.out.persistence.JdbcCalendarEvidenceRepository(
            jdbc, json);
    var provider = mock(com.seasonplan.reference.application.port.CalendarEvidenceClient.class);
    when(provider.evaluate(any()))
        .thenAnswer(
            call ->
                new com.seasonplan.reference.api.CalendarEvidence(
                    "calendar-v1-proposed",
                    "rules-14",
                    "scope-8",
                    call.getArgument(0),
                    now,
                    now,
                    now.plusSeconds(60),
                    List.of()));
    var freshness = mock(com.seasonplan.reference.application.port.CalendarEvidencePolicy.class);
    when(freshness.version()).thenReturn("freshness-v4");
    var reference =
        new com.seasonplan.reference.application.ReferenceDataService(
            provider, evidenceStore, freshness, clock);
    var calendar =
        new com.seasonplan.reference.api.NaturalCalendarValidation() {
          public List<String> validate(com.seasonplan.reference.api.CalendarRequest request) {
            return assess(request).findings();
          }

          public Assessment assess(com.seasonplan.reference.api.CalendarRequest request) {
            var receipt = reference.evaluate(request);
            return new Assessment(receipt.evidence().findings(), receipt);
          }
        };
    var funding = mock(com.seasonplan.season.api.ResourceEvidenceSource.class);
    var decisions =
        new com.seasonplan.season.adapter.out.fake.EducationalSeasonWindowConflictPolicy();
    var owner =
        new SeasonPlanService(
            plans,
            funding,
            audit(clock),
            commands,
            event -> {},
            calendar,
            clock,
            MaterialRevisionPersistenceTest::approvedRules,
            id -> List.of(),
            decisions,
            null,
            null,
            false,
            true);
    var input = SeasonPlanTestFixture.validPlanDraft("calendar-owner");
    input.setTargetTerritories(List.of("scope-z", "scope-a"));
    var launch = input.timeWindows().get(0);
    input.setSchedule(
        new com.seasonplan.shared.domain.SeasonSchedule(
            new com.seasonplan.shared.domain.TimeWindow(
                launch.start().minusDays(1), launch.end().plusDays(5)),
            launch,
            new com.seasonplan.shared.domain.TimeWindow(
                launch.start().plusDays(4), launch.end().plusDays(4))));
    var created = owner.createDraft(input, ActorRole.FAIRY_PLANNER, "calendar-owner");
    var funded =
        new com.seasonplan.season.api.ResourceEvidenceSource.Reservation(
            UUID.randomUUID(),
            created.id(),
            com.seasonplan.season.api.ResourceEvidenceSource.Status.CONFIRMED,
            null,
            1L,
            false);
    when(funding.latestFor(created.id())).thenReturn(Optional.of(funded));
    when(funding.confirmedFor(created.id())).thenReturn(Optional.of(funded));
    owner.submitForApproval(created.id(), ActorRole.FAIRY_PLANNER, "calendar-owner");
    owner.verify(created.id(), ActorRole.CHIEF_GUARDIAN, "calendar-chief");
    var approved =
        owner.approve(created.id(), "approved", ActorRole.CHIEF_GUARDIAN, "calendar-chief");
    var restarted = new JdbcSeasonPlanRepository(jdbc, json);
    var linked =
        restarted.approvedAcceptance(created.id(), approved.materialRevision()).orElseThrow();
    var receipt = evidenceStore.find(linked.calendarReceiptId()).orElseThrow();
    assertThat(receipt.policyVersion()).isEqualTo("freshness-v4");
    assertThat(receipt.evidence().ruleVersion()).isEqualTo("rules-14");
    assertThat(receipt.evidence().request().schedule()).isEqualTo(input.schedule());
    assertThat(receipt.evidence().request().targetTerritories())
        .containsExactly("scope-a", "scope-z");
    assertThat(restarted.materialHistory(created.id()).get(0).material().schedule())
        .isEqualTo(input.schedule());
    var calendarEvidence = new SeasonCalendarEvidence(restarted, () -> reference, true, true);
    assertThat(calendarEvidence.inspect(created.id()).blockers()).isEmpty();
    var expiredReference =
        new com.seasonplan.reference.application.ReferenceDataService(
            provider, evidenceStore, freshness, Clock.fixed(now.plusSeconds(60), ZoneOffset.UTC));
    assertThat(
            new SeasonCalendarEvidence(restarted, () -> expiredReference, true, true)
                .inspect(created.id())
                .blockers())
        .containsExactly("calendar-evidence");
    verify(provider, times(4)).evaluate(any());
    assertThat(restarted.approvedAcceptance(created.id(), approved.materialRevision()))
        .contains(linked);
    assertThatThrownBy(
            () ->
                restarted.recordAcceptance(
                    new PlanningAcceptance(
                        created.id(),
                        approved.materialRevision(),
                        approved.editVersion(),
                        PlanningAcceptance.Stage.APPROVED,
                        linked.calendarReceiptId(),
                        "forged",
                        "forged",
                        "calendar-chief",
                        now)))
        .hasMessageContaining("must match a plan written in this transaction");

    var renewalTime = now.plusSeconds(61);
    var renewalClock = Clock.fixed(renewalTime, ZoneOffset.UTC);
    var freshProvider =
        mock(com.seasonplan.reference.application.port.CalendarEvidenceClient.class);
    when(freshProvider.evaluate(any()))
        .thenAnswer(
            call -> {
              assertThat(
                      org.springframework.transaction.support.TransactionSynchronizationManager
                          .isActualTransactionActive())
                  .isFalse();
              return new com.seasonplan.reference.api.CalendarEvidence(
                  "calendar-v1-proposed",
                  "rules-15",
                  "scope-9",
                  call.getArgument(0),
                  renewalTime,
                  renewalTime,
                  renewalTime.plusSeconds(60),
                  List.of());
            });
    final var freshReference =
        new com.seasonplan.reference.application.ReferenceDataService(
            freshProvider, evidenceStore, freshness, renewalClock);
    final var approvalStore = new JdbcApprovalEvidenceStore(jdbc);
    var policy = mock(com.seasonplan.season.application.port.CalendarRenewalPolicy.class);
    when(policy.version()).thenReturn("test-renewal-v1");
    UUID account = UUID.randomUUID();
    jdbc.update(
        "insert into users(id,username,display_name) values (?,?,'Chief')",
        account,
        account.toString());
    jdbc.update("insert into user_roles(user_id,role) values (?,'CHIEF_GUARDIAN')", account);
    var actor =
        new com.seasonplan.identity.api.CurrentActor(
            account, "chief", Set.of(ActorRole.CHIEF_GUARDIAN));
    var failedAudit = mock(com.seasonplan.audit.api.AuditTrail.class);
    when(failedAudit.appendForObject(
            any(),
            anyString(),
            eq(com.seasonplan.audit.api.AuditAction.SEASON_CALENDAR_RENEWED),
            anyString(),
            anyString()))
        .thenThrow(new IllegalStateException("calendar audit failed"));
    var failing =
        new SeasonApprovalEvidenceService(
            restarted,
            approvalStore,
            commands,
            freshReference,
            null,
            policy,
            failedAudit,
            renewalClock);
    assertThatThrownBy(
            () -> failing.renewCalendar(created.id(), approved.materialRevision(), actor))
        .hasMessage("calendar audit failed");
    assertThat(approvalStore.latestCalendar(linked.editVersion())).isEmpty();
    var decisionsOwner =
        new SeasonApprovalEvidenceService(
            restarted,
            approvalStore,
            commands,
            freshReference,
            null,
            policy,
            audit(renewalClock),
            renewalClock);
    var bothFetched = new java.util.concurrent.CyclicBarrier(2);
    doAnswer(
            call -> {
              assertThat(
                      org.springframework.transaction.support.TransactionSynchronizationManager
                          .isActualTransactionActive())
                  .isFalse();
              bothFetched.await(10, java.util.concurrent.TimeUnit.SECONDS);
              return new com.seasonplan.reference.api.CalendarEvidence(
                  "calendar-v1-proposed",
                  "rules-15",
                  "scope-9",
                  call.getArgument(0),
                  renewalTime,
                  renewalTime,
                  renewalTime.plusSeconds(60),
                  List.of());
            })
        .when(freshProvider)
        .evaluate(any());
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    try {
      java.util.concurrent.Callable<Boolean> renew =
          () -> {
            try {
              decisionsOwner.renewCalendar(created.id(), approved.materialRevision(), actor);
              return true;
            } catch (com.seasonplan.shared.domain.DomainValidationException stale) {
              assertThat(stale.fieldErrors()).containsKey("approvalEvidence");
              return false;
            }
          };
      var first = pool.submit(renew);
      var second = pool.submit(renew);
      assertThat(
              List.of(
                  first.get(20, java.util.concurrent.TimeUnit.SECONDS),
                  second.get(20, java.util.concurrent.TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    } finally {
      pool.shutdownNow();
    }
    var renewal = approvalStore.latestCalendar(linked.editVersion()).orElseThrow();
    assertThat(
            jdbc.queryForObject(
                "select count(*) from season_calendar_renewals where approval_id=?",
                Integer.class,
                linked.editVersion()))
        .isEqualTo(1);
    assertThat(renewal.previousReceiptId()).isEqualTo(linked.calendarReceiptId());
    assertThat(renewal.actorId()).isEqualTo(account);
    assertThat(renewal.policyVersion()).isEqualTo("test-renewal-v1");
    var renewed =
        new SeasonCalendarEvidence(
            restarted, () -> freshReference, true, true, new JdbcApprovalEvidenceStore(jdbc));
    assertThat(renewed.inspect(created.id()).receiptId()).isEqualTo(renewal.receiptId());
    assertThat(renewed.inspect(created.id()).blockers()).isEmpty();
    assertThat(restarted.findById(created.id()).orElseThrow().editVersion())
        .isEqualTo(approved.editVersion());
    assertThat(restarted.approvedAcceptance(created.id(), approved.materialRevision()))
        .contains(linked);
    assertThat(restarted.materialHistory(created.id())).hasSize(1);
    var readyOwner =
        new SeasonPlanService(
            restarted,
            funding,
            audit(renewalClock),
            commands,
            event -> {},
            calendar,
            renewalClock,
            MaterialRevisionPersistenceTest::approvedRules,
            new com.seasonplan.season.api.SeasonReadiness() {
              public List<String> blockers(UUID plan) {
                return renewed.inspect(plan).blockers();
              }

              public Assessment assess(UUID plan) {
                var assessment = renewed.inspect(plan);
                return new Assessment(
                    assessment.blockers(),
                    assessment.receiptId(),
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    List.of(),
                    Set.of());
              }
            },
            decisions,
            null,
            null,
            false,
            true);
    assertThat(
            readyOwner
                .markRitualReady(created.id(), ActorRole.TALENT_COORDINATOR, "coordinator")
                .status())
        .isEqualTo(SeasonPlanStatus.RITUAL_READY);
    assertThat(
            jdbc.queryForObject(
                "select calendar_receipt_id from season_readiness_evidence where season_plan_id=?",
                UUID.class,
                created.id()))
        .isEqualTo(renewal.receiptId());
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "delete from season_calendar_renewals where receipt_id=?", renewal.receiptId()))
        .isInstanceOf(org.springframework.dao.DataAccessException.class);
  }

  @Test
  void simultaneousCreatesAreSerializedUnderThePolicyThatIncludesDrafts() throws Exception {
    var policy =
        new com.seasonplan.season.application.port.SeasonWindowConflictPolicy() {
          public String version() {
            return "test-including-drafts-v1";
          }

          public Map<String, List<String>> conflicts(
              PlanningAcceptance.Stage stage,
              SeasonWindowCandidate subject,
              List<SeasonWindowCandidate> others) {
            return others.stream()
                    .anyMatch(
                        other ->
                            other
                                .material()
                                .targetTerritories()
                                .equals(subject.material().targetTerritories()))
                ? Map.of("targetTerritories", List.of("fixture draft scope is occupied"))
                : Map.of();
          }
        };
    var clock = Clock.systemUTC();
    var service =
        new SeasonPlanService(
            plans,
            null,
            audit(clock),
            commands,
            event -> {},
            input -> List.of(),
            clock,
            TestExecutionRules::snapshot,
            id -> List.of(),
            policy,
            null,
            null,
            true,
            false);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
    var barrier = new java.util.concurrent.CyclicBarrier(2);
    var territory = "race-" + UUID.randomUUID();
    java.util.concurrent.Callable<Boolean> attempt =
        () -> {
          var input = SeasonPlanTestFixture.validPlanDraft("race");
          input.setTargetTerritories(List.of(territory));
          barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
          try {
            service.createDraft(input, ActorRole.FAIRY_PLANNER, "race");
            return true;
          } catch (com.seasonplan.shared.domain.DomainValidationException conflict) {
            assertThat(conflict.fieldErrors()).containsKey("targetTerritories");
            return false;
          }
        };
    try {
      var one = pool.submit(attempt);
      var two = pool.submit(attempt);
      assertThat(
              List.of(
                  one.get(15, java.util.concurrent.TimeUnit.SECONDS),
                  two.get(15, java.util.concurrent.TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    } finally {
      pool.shutdownNow();
    }
    assertThat(
            plans.findAll().stream()
                .filter(value -> value.targetTerritories().equals(List.of(territory)))
                .toList())
        .hasSize(1);
  }

  @Test
  void archiveTemplatePolicyControlsVisibilityAndNewDraftContainsOnlyMaterial() {
    var source =
        SeasonPlan.rehydrate(
            UUID.randomUUID(),
            "SPRING",
            List.of("template-a"),
            SeasonPlanTestFixture.validPlanDraft("old-owner").timeWindows(),
            Map.of("bloom", "early"),
            SeasonPlanTestFixture.validPlanDraft("old-owner").targetClimateMetrics(),
            SeasonPlanStatus.ARCHIVED,
            "old approval",
            List.of(new ChecklistItem("old evidence", true)),
            "old-owner",
            "chief",
            Instant.EPOCH,
            Instant.EPOCH,
            new MaterialRevisionStamp(
                1, "old-owner", Instant.EPOCH, MaterialRevisionStamp.Reason.CREATE));
    source.pinExecutionRules(TestExecutionRules.snapshot());
    commands.create(() -> plans.save(source));
    var policy =
        new com.seasonplan.season.application.port.SeasonTemplatePolicy() {
          public String version() {
            return "test-archive-access-v1";
          }

          public boolean mayCopy(String actor, Archived value) {
            return actor.equals("allowed-planner") && source.id().equals(value.id());
          }

          public List<UUID> rank(
              String actor, MaterialParameters proposal, List<Archived> visible) {
            return visible.stream().map(Archived::id).toList();
          }
        };
    var clock = Clock.systemUTC();
    var service =
        new SeasonPlanService(
            plans,
            null,
            audit(clock),
            commands,
            event -> {},
            input -> List.of(),
            clock,
            MaterialRevisionPersistenceTest::approvedRules,
            id -> List.of(),
            new com.seasonplan.season.adapter.out.fake.EducationalSeasonWindowConflictPolicy(),
            null,
            policy,
            true,
            false);
    var allowed = ActorRole.FAIRY_PLANNER;
    assertThat(service.suggestTemplates(source, allowed, "other").candidates()).isEmpty();
    assertThatThrownBy(() -> service.copyDraft(source.id(), allowed, "other"))
        .isInstanceOf(com.seasonplan.identity.api.AccessDeniedForRoleException.class);
    assertThat(service.suggestTemplates(source, allowed, "allowed-planner").candidates())
        .singleElement()
        .satisfies(candidate -> assertThat(candidate.archivedPlanId()).isEqualTo(source.id()));
    var copy = service.copyDraft(source.id(), allowed, "allowed-planner");
    assertThat(copy.id()).isNotEqualTo(source.id());
    assertThat(copy.materialSnapshot()).isEqualTo(source.materialSnapshot());
    assertThat(copy.materialRevision()).isOne();
    assertThat(copy.status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(copy.approvalComment()).isNull();
    assertThat(copy.approvalConditions()).isEmpty();
    assertThat(copy.readinessChecklist()).allSatisfy(item -> assertThat(item.complete()).isFalse());
    assertThat(copy.executionRules().seasonalCatalogVersion()).isEqualTo("approved-test-v2");
    assertThat(plans.approvedAcceptance(copy.id(), 1)).isEmpty();
    assertThat(plans.findById(source.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ARCHIVED);
  }

  @Test
  void legacyEditRequiresApprovedMappingAndNeverDropsAnExistingTypedSchedule() {
    var clock = Clock.systemUTC();
    var policy = new com.seasonplan.season.adapter.out.fake.EducationalSeasonWindowConflictPolicy();
    var input = SeasonPlanTestFixture.validPlanDraft("mapping-owner");
    input.setTargetTerritories(List.of("legacy-mapping-fixture"));
    var unavailable =
        new SeasonPlanService(
            plans,
            null,
            audit(clock),
            commands,
            event -> {},
            request -> List.of(),
            clock,
            MaterialRevisionPersistenceTest::approvedRules,
            id -> List.of(),
            policy,
            null,
            null,
            false,
            false);
    assertThatThrownBy(
            () -> unavailable.createDraft(input, ActorRole.FAIRY_PLANNER, "mapping-owner"))
        .isInstanceOfSatisfying(
            com.seasonplan.season.api.PlanningPolicyUnavailableException.class,
            error -> assertThat(error.policy()).isEqualTo("legacy-schedule-mapping"));
    var source = input.timeWindows().get(0);
    var named =
        new com.seasonplan.shared.domain.SeasonSchedule(
            new com.seasonplan.shared.domain.TimeWindow(
                source.start().minusDays(1), source.end().plusDays(5)),
            source,
            new com.seasonplan.shared.domain.TimeWindow(
                source.start().plusDays(4), source.end().plusDays(4)));
    var mapping =
        new com.seasonplan.season.application.port.LegacyScheduleMapping() {
          public String version() {
            return "test-approved-legacy-mapping-v3";
          }

          public com.seasonplan.shared.domain.SeasonSchedule map(MaterialParameters source) {
            return named;
          }
        };
    var owner =
        new SeasonPlanService(
            plans,
            null,
            audit(clock),
            commands,
            event -> {},
            request -> List.of(),
            clock,
            MaterialRevisionPersistenceTest::approvedRules,
            id -> List.of(),
            policy,
            mapping,
            null,
            false,
            false);
    var created = owner.createDraft(input, ActorRole.FAIRY_PLANNER, "mapping-owner");
    assertThat(plans.materialHistory(created.id()).get(0).material().schedule()).isEqualTo(named);
    assertThat(
            jdbc.queryForObject(
                "select schedule_provenance from season_planning_acceptance where edit_version=?",
                String.class,
                created.editVersion()))
        .isEqualTo(mapping.version());
    var resaved =
        unavailable.updateDraft(
            created.id(), created.editVersion(), input, ActorRole.FAIRY_PLANNER, "mapping-owner");
    assertThat(resaved.materialRevision()).isEqualTo(created.materialRevision());
    assertThat(resaved.schedule()).isEqualTo(named);
    input.setTargetTerritories(List.of("changed-scope"));
    assertThatThrownBy(
            () ->
                unavailable.updateDraft(
                    created.id(),
                    resaved.editVersion(),
                    input,
                    ActorRole.FAIRY_PLANNER,
                    "mapping-owner"))
        .isInstanceOfSatisfying(
            com.seasonplan.season.api.PlanningPolicyUnavailableException.class,
            error -> assertThat(error.policy()).isEqualTo("legacy-schedule-mapping"));
    assertThat(plans.findById(created.id()).orElseThrow().editVersion())
        .isEqualTo(resaved.editVersion());
  }

  private static com.seasonplan.audit.application.AuditLogService audit(Clock clock) {
    return new com.seasonplan.audit.application.AuditLogService(
        new com.seasonplan.audit.adapter.out.persistence.JdbcAuditLogRepository(jdbc), clock);
  }

  private static com.seasonplan.reference.domain.ExecutionRuleSnapshot approvedRules() {
    var rules = TestExecutionRules.snapshot();
    return new com.seasonplan.reference.domain.ExecutionRuleSnapshot(
        rules.version(),
        rules.metrics(),
        rules.requiredEvents(),
        rules.seasons(),
        "approved-test-v2");
  }

  private SeasonPlan draft() {
    var input = SeasonPlanTestFixture.validPlanDraft("creator");
    var value =
        SeasonPlan.createDraft(
            UUID.randomUUID(),
            input.seasonType(),
            input.targetTerritories(),
            input.timeWindows(),
            input.naturalPhenomenonParameters(),
            input.targetClimateMetrics(),
            List.of(),
            "creator",
            Instant.now());
    value.setTargetTerritories(List.of("south", "north"));
    var first = input.timeWindows().get(0);
    value.setTimeWindows(
        List.of(
            new com.seasonplan.shared.domain.TimeWindow(
                first.end().plusHours(1), first.end().plusHours(2)),
            first));
    value.pinExecutionRules(TestExecutionRules.snapshot());
    return value;
  }
}
