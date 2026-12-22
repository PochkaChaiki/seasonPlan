package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.pollen.application.PollenService;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.season.application.SeasonPlanService;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.application.MagicTaskService;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.MagicTask;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SeasonPlanServiceTest {

  private SeasonPlanTestFixture fixture;
  private SeasonPlanService seasonPlans;
  private PollenService pollenReservations;
  private MagicTaskService magicTasks;

  @BeforeEach
  void setUp() {
    fixture = SeasonPlanTestFixture.create();
    seasonPlans = fixture.seasonPlanService();
    pollenReservations = fixture.pollenService();
    magicTasks = fixture.magicTaskService();
  }

  @Test
  void markRitualReadyRejectsCriticalIncidentEvenWhenBlockersAreEmpty() {
    var approved = approvedPlan();
    var readiness =
        new com.seasonplan.season.api.SeasonReadiness() {
          public List<String> blockers(java.util.UUID id) {
            return List.of();
          }

          public Assessment assess(java.util.UUID id) {
            return new Assessment(
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                List.of(java.util.UUID.randomUUID()),
                java.util.Set.of());
          }
        };
    var service =
        new SeasonPlanService(
            fixture.seasonRepository(),
            null,
            fixture.auditLogService(),
            new DirectTestTransaction(),
            null,
            null,
            java.time.Clock.systemUTC(),
            () -> TestExecutionRules.snapshot(),
            readiness,
            null,
            null,
            null,
            true,
            false);
    assertThatThrownBy(
            () ->
                service.markRitualReady(approved.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(service.get(approved.id()).status()).isEqualTo(SeasonPlanStatus.APPROVED);
  }

  @Test
  void missingDeploymentRulesBlockCreationBeforePersistenceWithFieldError() {
    var plans =
        org.mockito.Mockito.mock(com.seasonplan.season.application.port.SeasonPlanRepository.class);
    var service =
        new SeasonPlanService(
            plans,
            null,
            null,
            new DirectTestTransaction(),
            null,
            new com.seasonplan.reference.application.CalendarValidationService(
                new com.seasonplan.reference.adapter.out.fake.AllowingNaturalCalendarClient()),
            java.time.Clock.systemUTC(),
            () -> {
              throw new IllegalStateException("secret config value");
            },
            id -> List.of(),
            new com.seasonplan.season.adapter.out.fake.EducationalSeasonWindowConflictPolicy(),
            null,
            null,
            true,
            false);
    assertThatThrownBy(
            () ->
                service.createDraft(
                    SeasonPlanTestFixture.validPlanDraft("planner"),
                    ActorRole.FAIRY_PLANNER,
                    "planner"))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            ex -> {
              assertThat(ex.fieldErrors()).containsKey("executionRules");
              assertThat(ex.fieldErrors().toString()).doesNotContain("secret config value");
            });
    org.mockito.Mockito.verifyNoInteractions(plans);
  }

  @Test
  void plannerCanCreateValidDraftAndInvalidDraftReturnsFieldErrors() {
    SeasonPlan created =
        seasonPlans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner-1"),
            ActorRole.FAIRY_PLANNER,
            "planner-1");

    assertThat(created.status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(fixture.auditLogService().entriesFor(created.id()))
        .extracting("action")
        .containsExactly(AuditAction.SEASON_PLAN_CREATED);

    assertThatThrownBy(
            () ->
                seasonPlans.createDraft(
                    SeasonPlanTestFixture.invalidPlanDraft(), ActorRole.FAIRY_PLANNER, "planner-1"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsKeys(
                        "seasonType",
                        "timeWindows",
                        "targetTerritories",
                        "naturalPhenomenonParameters",
                        "targetClimateMetrics"));
  }

  @Test
  void missingOrNonFiniteCatalogTargetsBlockCreation() {
    var draft = SeasonPlanTestFixture.validPlanDraft("planner");
    draft.setTargetClimateMetrics(java.util.Map.of("temperature", 20.0));
    assertThatThrownBy(() -> seasonPlans.createDraft(draft, ActorRole.FAIRY_PLANNER, "planner"))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            ex -> assertThat(ex.fieldErrors()).containsKey("targetClimateMetrics"));
    draft.setTargetClimateMetrics(
        java.util.Map.of("temperature", Double.NaN, "humidity", 60.0, "pollen_density", 1.0));
    assertThatThrownBy(() -> seasonPlans.createDraft(draft, ActorRole.FAIRY_PLANNER, "planner"))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void overlappingTimeWindowsBlockSave() {
    var draft = SeasonPlanTestFixture.validPlanDraft("planner-1");
    draft.setTimeWindows(
        List.of(
            new TimeWindow(
                LocalDateTime.parse("2026-03-01T09:00:00"),
                LocalDateTime.parse("2026-03-01T12:00:00")),
            new TimeWindow(
                LocalDateTime.parse("2026-03-01T11:00:00"),
                LocalDateTime.parse("2026-03-01T15:00:00"))));

    assertThatThrownBy(() -> seasonPlans.createDraft(draft, ActorRole.FAIRY_PLANNER, "planner-1"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsEntry("timeWindows", List.of("time windows must not overlap")));
  }

  @Test
  void anotherPlannerCannotUpdateTheCreatorsDraft() {
    SeasonPlan draft =
        seasonPlans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("owner"), ActorRole.FAIRY_PLANNER, "owner");
    final var auditBefore = List.copyOf(fixture.auditLogService().entriesFor(draft.id()));
    final var eventsBefore = fixture.reviewEvents();
    var changed = SeasonPlanTestFixture.validPlanDraft("other");
    changed.setSeasonType("SUMMER");
    assertThatThrownBy(
            () ->
                seasonPlans.updateDraft(
                    draft.id(), draft.editVersion(), changed, ActorRole.FAIRY_PLANNER, "other"))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThat(seasonPlans.get(draft.id()).seasonType()).isEqualTo("SPRING");
    assertThat(seasonPlans.get(draft.id()).status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(fixture.auditLogService().entriesFor(draft.id())).isEqualTo(auditBefore);
    assertThat(fixture.reviewEvents()).isEqualTo(eventsBefore);
    assertThat(
            seasonPlans
                .updateDraft(
                    draft.id(), draft.editVersion(), changed, ActorRole.FAIRY_PLANNER, "owner")
                .seasonType())
        .isEqualTo("SUMMER");
  }

  @Test
  void anotherPlannerCannotSubmitTheCreatorsDraft() {
    SeasonPlan draft =
        seasonPlans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("owner"), ActorRole.FAIRY_PLANNER, "owner");
    var auditBefore = List.copyOf(fixture.auditLogService().entriesFor(draft.id()));
    var eventsBefore = fixture.reviewEvents();
    assertThatThrownBy(
            () -> seasonPlans.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "other"))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThat(seasonPlans.get(draft.id()).seasonType()).isEqualTo("SPRING");
    assertThat(seasonPlans.get(draft.id()).status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(fixture.auditLogService().entriesFor(draft.id())).isEqualTo(auditBefore);
    assertThat(fixture.reviewEvents()).isEqualTo(eventsBefore);
    assertThat(seasonPlans.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "owner").status())
        .isEqualTo(SeasonPlanStatus.SUBMITTED);
  }

  @Test
  void plannerCanSubmitValidDraft() {
    SeasonPlan draft =
        seasonPlans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner-1"),
            ActorRole.FAIRY_PLANNER,
            "planner-1");

    SeasonPlan submitted =
        seasonPlans.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "planner-1");

    assertThat(seasonPlans.get(submitted.id()).status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
    assertThat(fixture.auditLogService().entriesFor(draft.id()))
        .extracting("action")
        .contains(AuditAction.SEASON_PLAN_SUBMITTED);
  }

  @Test
  void activeConflictScopeBlocksCreateAndEditBeforeSavingMaterial() {
    final var existing = submittedPlan();
    assertThatThrownBy(
            () ->
                seasonPlans.createDraft(
                    SeasonPlanTestFixture.validPlanDraft("other"),
                    ActorRole.FAIRY_PLANNER,
                    "other"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsKey("targetTerritories"));
    var separate = SeasonPlanTestFixture.validPlanDraft("other");
    separate.setTargetTerritories(List.of("separate"));
    var draft = seasonPlans.createDraft(separate, ActorRole.FAIRY_PLANNER, "other");
    assertThatThrownBy(
            () ->
                seasonPlans.updateDraft(
                    draft.id(),
                    draft.editVersion(),
                    SeasonPlanTestFixture.validPlanDraft("other"),
                    ActorRole.FAIRY_PLANNER,
                    "other"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsKey("targetTerritories"));
    assertThat(seasonPlans.get(draft.id()).editVersion()).isEqualTo(draft.editVersion());
    assertThat(seasonPlans.get(existing.id()).status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
  }

  @Test
  void reviewRejectsOverlappingTerritoryInAnotherApplicablePlan() {
    final SeasonPlan first = submittedPlan();
    SeasonPlan secondDraft = SeasonPlanTestFixture.validPlanDraft("planner-2");
    secondDraft.setTargetTerritories(List.of("south-grove"));
    SeasonPlan second = seasonPlans.createDraft(secondDraft, ActorRole.FAIRY_PLANNER, "planner-2");
    seasonPlans.submitForApproval(second.id(), ActorRole.FAIRY_PLANNER, "planner-2");
    // Simulate conflicting legacy/imported data; review must still recheck it.
    var imported = fixture.seasonRepository().findById(second.id()).orElseThrow();
    imported.returnForRevision("import", "operator", java.time.Instant.now());
    var material = SeasonPlanTestFixture.validPlanDraft("planner-2");
    material.setTargetTerritories(List.of(" NORTH-GROVE "));
    imported.updateDraftFieldsFrom(material, "operator", java.time.Instant.now());
    imported.submit("operator", java.time.Instant.now());
    fixture.seasonRepository().save(imported);
    assertThatThrownBy(() -> seasonPlans.verify(first.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsKey("targetTerritories"));
    assertThat(seasonPlans.get(first.id()).status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
  }

  @Test
  void approvalRechecksTerritoryConflictsAfterVerification() {
    SeasonPlan first = submittedPlan();
    confirmPollen(first);
    seasonPlans.verify(first.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    var otherDraft = SeasonPlanTestFixture.validPlanDraft("planner-2");
    otherDraft.setTargetTerritories(List.of("south-grove"));
    var other = seasonPlans.createDraft(otherDraft, ActorRole.FAIRY_PLANNER, "planner-2");
    seasonPlans.submitForApproval(other.id(), ActorRole.FAIRY_PLANNER, "planner-2");
    // Simulate legacy/imported conflict after verification.
    var imported = fixture.seasonRepository().findById(other.id()).orElseThrow();
    imported.returnForRevision("import", "operator", java.time.Instant.now());
    var material = SeasonPlanTestFixture.validPlanDraft("planner-2");
    material.setTargetTerritories(first.targetTerritories());
    imported.updateDraftFieldsFrom(material, "operator", java.time.Instant.now());
    imported.submit("operator", java.time.Instant.now());
    fixture.seasonRepository().save(imported);
    assertThatThrownBy(
            () -> seasonPlans.approve(first.id(), "ok", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsKey("targetTerritories"));
    assertThat(seasonPlans.get(first.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
  }

  @Test
  void verifyRequiresGuardianAndEnqueuesAuditAndNotification() {
    SeasonPlan submitted = submittedPlan();
    assertThatThrownBy(
            () -> seasonPlans.verify(submitted.id(), ActorRole.FAIRY_PLANNER, "planner-1"))
        .isInstanceOf(AccessDeniedForRoleException.class);
    SeasonPlan verified =
        seasonPlans.verify(submitted.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    assertThat(verified.status()).isEqualTo(SeasonPlanStatus.VERIFIED);
    assertThat(fixture.auditLogService().entriesFor(submitted.id()))
        .extracting("action")
        .contains(AuditAction.SEASON_PLAN_VERIFIED);
    assertThat(fixture.reviewEvents())
        .anySatisfy(
            event -> {
              assertThat(event.type()).isEqualTo("SEASON_PLAN_VERIFIED");
              assertThat(event.recipients()).containsExactly("planner-1");
              assertThat(event.channels())
                  .containsExactlyInAnyOrder(
                      com.seasonplan.notification.api.NotificationOutbox.Channel.IN_APP,
                      com.seasonplan.notification.api.NotificationOutbox.Channel.EMAIL);
            });
  }

  @Test
  void verifiedPlanCanBeReturnedOnlyWithReason() {
    SeasonPlan submitted = submittedPlan();
    seasonPlans.verify(submitted.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    assertThatThrownBy(
            () ->
                seasonPlans.returnForRevision(
                    submitted.id(), " ", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(
            seasonPlans
                .returnForRevision(submitted.id(), "revise", ActorRole.CHIEF_GUARDIAN, "guardian-1")
                .status())
        .isEqualTo(SeasonPlanStatus.DRAFT);
  }

  @Test
  void confirmedPollenDoesNotPermitDirectApprovalFromSubmitted() {
    SeasonPlan submitted = submittedPlan();
    confirmPollen(submitted);
    assertThatThrownBy(
            () ->
                seasonPlans.approve(
                    submitted.id(), "approved", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasonPlans.get(submitted.id()).status()).isEqualTo(SeasonPlanStatus.SUBMITTED);
    assertThat(fixture.reviewEvents())
        .extracting(NotificationOutbox.Event::type)
        .containsExactly("SEASON_PLAN_SUBMITTED");
    assertThat(fixture.auditLogService().entriesFor(submitted.id()))
        .extracting("action")
        .doesNotContain(AuditAction.SEASON_PLAN_APPROVED);
  }

  @Test
  void chiefGuardianCanApproveVerifiedPlan() {
    SeasonPlan submitted = submittedPlan();
    confirmPollen(submitted);
    seasonPlans.verify(submitted.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");

    SeasonPlan approved =
        seasonPlans.approve(
            submitted.id(), "approved for spring", ActorRole.CHIEF_GUARDIAN, "guardian-1");

    assertThat(approved.status()).isEqualTo(SeasonPlanStatus.APPROVED);
    assertThat(approved.approvalComment()).isEqualTo("approved for spring");
    assertThat(fixture.reviewEvents())
        .anyMatch(event -> event.type().equals("SEASON_PLAN_APPROVED"));
    assertThat(fixture.auditLogService().entriesFor(submitted.id()))
        .extracting("action")
        .contains(AuditAction.SEASON_PLAN_APPROVED);
  }

  @Test
  void approvalRequiresAnExistingConfirmedReservation() {
    SeasonPlan submitted = submittedPlan();
    seasonPlans.verify(submitted.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");

    assertThatThrownBy(
            () ->
                seasonPlans.approve(
                    submitted.id(), "approved", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasonPlans.get(submitted.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
    assertThat(fixture.auditLogService().entriesFor(submitted.id()))
        .extracting("action")
        .doesNotContain(AuditAction.SEASON_PLAN_APPROVED);
  }

  @Test
  void pendingReservationBlocksApproval() {
    SeasonPlan submitted = submittedPlan();
    pollenReservations.requestReservation(
        submitted.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlans.verify(submitted.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");

    assertThatThrownBy(
            () ->
                seasonPlans.approve(
                    submitted.id(), "approved", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasonPlans.get(submitted.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
  }

  @Test
  void chiefGuardianCanReturnSubmittedPlanOnlyWithComment() {
    SeasonPlan submitted = submittedPlan();

    assertThatThrownBy(
            () ->
                seasonPlans.returnForRevision(
                    submitted.id(), " ", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsKey("comment"));

    SeasonPlan returned =
        seasonPlans.returnForRevision(
            submitted.id(), "revise target climate", ActorRole.CHIEF_GUARDIAN, "guardian-1");

    assertThat(returned.status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(returned.approvalComment()).isEqualTo("revise target climate");
    assertThat(fixture.reviewEvents())
        .anyMatch(event -> event.type().equals("SEASON_PLAN_RETURNED"));
    assertThat(fixture.auditLogService().entriesFor(submitted.id()))
        .extracting("action")
        .contains(AuditAction.SEASON_PLAN_RETURNED);
  }

  @Test
  void rejectedLookupWithoutAppliedReviewEvidenceBlocksApprovalWithoutReturning() {
    SeasonPlan submitted = submittedPlan();
    PollenReservation reservation =
        pollenReservations.requestReservation(
            submitted.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenReservations.rejectReservation(
        reservation.id(), "not enough stock", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlans.verify(submitted.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    assertThatThrownBy(
            () ->
                seasonPlans.approve(
                    submitted.id(), "approve", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasonPlans.get(submitted.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
    assertThat(fixture.auditLogService().entriesFor(submitted.id()))
        .extracting("action")
        .doesNotContain(AuditAction.SEASON_PLAN_RETURNED);
    assertThat(fixture.reviewEvents())
        .noneMatch(event -> event.type().equals("SEASON_PLAN_RETURNED"));
  }

  @Test
  void pendingReplacementBlocksApproval() {
    SeasonPlan plan = submittedPlan();
    confirmPollen(plan);
    pollenReservations.requestReservation(plan.id(), 120, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlans.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    assertThatThrownBy(
            () ->
                seasonPlans.approve(plan.id(), "approved", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasonPlans.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
  }

  @Test
  void rejectedAndPendingReplacementBlockReadiness() {
    SeasonPlan plan = submittedPlan();
    confirmPollen(plan);
    PollenReservation replacement =
        pollenReservations.requestReservation(
            plan.id(), 120, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    assertThat(seasonPlans.calculateChecklist(plan.id())).containsKey("pollen-confirmed");
    pollenReservations.rejectReservation(
        replacement.id(), "capacity", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    assertThat(seasonPlans.calculateChecklist(plan.id())).containsKey("pollen-confirmed");
  }

  @Test
  void rejectedReplacementBlocksApprovalDespitePriorConfirmation() {
    SeasonPlan plan = submittedPlan();
    confirmPollen(plan);
    PollenReservation replacement =
        pollenReservations.requestReservation(
            plan.id(), 120, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenReservations.rejectReservation(
        replacement.id(), "capacity", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    seasonPlans.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    assertThatThrownBy(
            () ->
                seasonPlans.approve(plan.id(), "approved", ActorRole.CHIEF_GUARDIAN, "guardian-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasonPlans.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
  }

  @Test
  void unevidencedApprovalConditionBlocksReadyEvenWhenAllStandardChecksAndManualFlagPass() {
    SeasonPlan plan = submittedPlan();
    confirmPollen(plan);
    seasonPlans.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    var condition =
        new com.seasonplan.season.domain.ApprovalCondition(
            "weather-evidence", "Weather", "Calibration", ActorRole.TALENT_COORDINATOR);
    seasonPlans.approve(
        plan.id(), "conditional", List.of(condition), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    prepareRequiredTasks(plan);
    seasonPlans.completeItem(
        plan.id(), "calendar-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-1");
    seasonPlans.completeItem(
        plan.id(), "roles-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-1");
    seasonPlans.completeItem(
        plan.id(), "weather-evidence", ActorRole.TALENT_COORDINATOR, "coordinator-1");
    assertThat(seasonPlans.calculateChecklist(plan.id())).containsOnlyKeys("weather-evidence");
    assertThatThrownBy(
            () ->
                seasonPlans.markRitualReady(
                    plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator-1"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(seasonPlans.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.APPROVED);
  }

  @Test
  void ritualReadyIsBlockedUntilChecklistReservationTasksAndAssignmentsAreComplete() {
    SeasonPlan approved = approvedPlan();
    pollenReservations.requestReservation(
        approved.id(), java.util.UUID.randomUUID(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");

    assertThatThrownBy(
            () ->
                seasonPlans.markRitualReady(
                    approved.id(), ActorRole.TALENT_COORDINATOR, "coordinator-1"))
        .isInstanceOf(DomainValidationException.class)
        .satisfies(
            error ->
                assertThat(((DomainValidationException) error).fieldErrors())
                    .containsKeys(
                        "pollen-confirmed",
                        "category:WEATHER",
                        "category:POLLEN",
                        "readinessChecklist"));
  }

  @Test
  void ritualReadyIsAllowedWhenReadinessChecksPass() {
    SeasonPlan approved = approvedPlan();
    PollenReservation reservation =
        pollenReservations.requestReservation(
            approved.id(), java.util.UUID.randomUUID(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenReservations.confirmReservation(
        reservation.id(), 100, "within limit", ActorRole.POLLEN_GUARDIAN, "pollen-1");
    prepareRequiredTasks(approved);
    seasonPlans.completeItem(
        approved.id(), "calendar-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-1");
    seasonPlans.completeItem(
        approved.id(), "roles-reviewed", ActorRole.TALENT_COORDINATOR, "coordinator-1");

    var auditBefore = List.copyOf(fixture.auditLogService().entriesFor(approved.id()));
    var outboxBefore = fixture.reviewEvents();
    assertThatThrownBy(
            () -> seasonPlans.markRitualReady(approved.id(), ActorRole.POLLEN_GUARDIAN, "pollen-1"))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThat(seasonPlans.get(approved.id()).status()).isEqualTo(SeasonPlanStatus.APPROVED);
    assertThat(fixture.auditLogService().entriesFor(approved.id())).isEqualTo(auditBefore);
    assertThat(fixture.reviewEvents()).isEqualTo(outboxBefore);

    SeasonPlan ready =
        seasonPlans.markRitualReady(approved.id(), ActorRole.TALENT_COORDINATOR, "coordinator-1");

    assertThat(ready.status()).isEqualTo(SeasonPlanStatus.RITUAL_READY);
    assertThat(fixture.auditLogService().entriesFor(approved.id()))
        .extracting("action")
        .contains(
            AuditAction.POLLEN_RESERVATION_CONFIRMED,
            AuditAction.MAGIC_TASK_CREATED,
            AuditAction.FAIRY_ASSIGNED,
            AuditAction.SEASON_MARKED_RITUAL_READY);
  }

  @Test
  void rolesAreEnforcedForCommands() {
    assertThatThrownBy(
            () ->
                seasonPlans.createDraft(
                    SeasonPlanTestFixture.validPlanDraft("guardian-1"),
                    ActorRole.CHIEF_GUARDIAN,
                    "guardian-1"))
        .isInstanceOf(AccessDeniedForRoleException.class);

    SeasonPlan submitted = submittedPlan();

    assertThatThrownBy(
            () ->
                seasonPlans.approve(
                    submitted.id(), "approved", ActorRole.FAIRY_PLANNER, "planner-1"))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  private void prepareRequiredTasks(SeasonPlan plan) {
    String[] categories = {"WEATHER", "POLLEN"};
    String[] roles = {"RITUAL_LEAD", "WEATHER_WEAVER"};
    for (int i = 0; i < categories.length; i++) {
      MagicTask base = SeasonPlanTestFixture.validTaskDraft();
      MagicTask draft =
          new MagicTask(
              base.title(),
              base.description(),
              base.requiredTalent(),
              base.timeWindow(),
              com.seasonplan.work.domain.MagicTaskStatus.READY,
              categories[i]);
      MagicTask task =
          magicTasks.createTask(plan.id(), draft, ActorRole.TALENT_COORDINATOR, "coordinator-1");
      magicTasks.assignFairy(
          task.id(),
          "fairy-" + i,
          roles[i],
          "SPRING_WEATHER",
          AssignmentStatus.CONFIRMED,
          ActorRole.TALENT_COORDINATOR,
          "coordinator-1");
    }
  }

  private SeasonPlan submittedPlan() {
    SeasonPlan draft =
        seasonPlans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner-1"),
            ActorRole.FAIRY_PLANNER,
            "planner-1");
    return seasonPlans.submitForApproval(draft.id(), ActorRole.FAIRY_PLANNER, "planner-1");
  }

  private void confirmPollen(SeasonPlan plan) {
    PollenReservation reservation =
        pollenReservations.requestReservation(
            plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "pollen-1");
    pollenReservations.confirmReservation(
        reservation.id(), 100, "within limit", ActorRole.POLLEN_GUARDIAN, "pollen-1");
  }

  private SeasonPlan approvedPlan() {
    SeasonPlan submitted = submittedPlan();
    confirmPollen(submitted);
    seasonPlans.verify(submitted.id(), ActorRole.CHIEF_GUARDIAN, "guardian-1");
    return seasonPlans.approve(submitted.id(), "approved", ActorRole.CHIEF_GUARDIAN, "guardian-1");
  }
}
