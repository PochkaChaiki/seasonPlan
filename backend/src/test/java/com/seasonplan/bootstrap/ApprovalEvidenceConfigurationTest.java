package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.PlanningPolicyUnavailableException;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import com.seasonplan.season.api.SeasonApprovalEvidence.ConditionReceipt;
import com.seasonplan.season.application.port.ApprovalConditionPolicy;
import com.seasonplan.season.application.port.ApprovalEvidenceStore;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.ApprovalCondition;
import com.seasonplan.season.domain.ChecklistItem;
import com.seasonplan.season.domain.PlanningAcceptance;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.shared.domain.DomainValidationException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ApprovalEvidenceConfigurationTest {
  private static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");
  private static final String CHECK = "calibration";
  private final CurrentActor owner =
      new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
  private final SeasonPlanRepository plans = mock(SeasonPlanRepository.class);
  private final ApprovalEvidenceStore store = mock(ApprovalEvidenceStore.class);
  private final AuditTrail audit = mock(AuditTrail.class);
  private final UUID approvalId = UUID.randomUUID();
  private final List<ConditionReceipt> receipts = new ArrayList<>();
  private final SeasonPlan plan =
      SeasonPlan.createDraft(
          UUID.randomUUID(),
          "SPRING",
          List.of(),
          List.of(),
          Map.of(),
          Map.of(),
          List.of(new ChecklistItem(CHECK, true)),
          "planner",
          NOW);

  ApprovalEvidenceConfigurationTest() {
    when(plans.findById(plan.id())).thenReturn(Optional.of(plan));
    when(plans.approvedAcceptance(plan.id(), 1)).thenReturn(Optional.of(acceptance(approvalId)));
    when(store.conditions(any()))
        .thenAnswer(
            call ->
                receipts.stream()
                    .filter(receipt -> receipt.approvalId().equals(call.getArgument(0)))
                    .toList());
    doAnswer(
            call -> {
              receipts.add(call.getArgument(0));
              return null;
            })
        .when(store)
        .append(any(ConditionReceipt.class));
  }

  @Test
  void educationalDefaultRecordsOnlyVerifiedScopedChecklistEvidenceAndReplaysOnce() {
    approve("checklist:" + CHECK);
    for (String profile : List.of("dev", "test")) {
      receipts.clear();
      runner(profile)
          .run(
              context -> {
                var service = context.getBean(SeasonApprovalEvidence.class);
                var receipt = satisfy(service, reference());
                assertThat(receipt.approvalId()).isEqualTo(approvalId);
                assertThat(receipt.evidenceReference()).isEqualTo(reference());
                assertThat(receipt.policyVersion())
                    .isEqualTo("educational-checklist-approval-condition-v1");
                assertThat(receipt.actorId()).isEqualTo(owner.userId());
                assertThat(receipt.recordedAt()).isEqualTo(NOW);
                assertThat(satisfy(service, reference())).isEqualTo(receipt);
                assertThat(receipts).containsExactly(receipt);
                assertThat(service.validConditions(plan.id())).containsExactly(receipt);
              });
    }
  }

  @Test
  void defaultAndProductionProfilesFailClosedEvenWithCompletedEvidence() {
    approve("checklist:" + CHECK);
    for (String[] profiles :
        List.of(
            new String[0],
            new String[] {"prod"},
            new String[] {"production"},
            new String[] {"dev", "prod"},
            new String[] {"test", "production"})) {
      runner(profiles)
          .run(
              context ->
                  assertThatThrownBy(
                          () -> satisfy(context.getBean(SeasonApprovalEvidence.class), reference()))
                      .isInstanceOf(PlanningPolicyUnavailableException.class));
    }
    assertThat(receipts).isEmpty();
    verifyNoInteractions(audit);
  }

  @Test
  void configuredPolicyOverridesEducationalAndProductionDefaults() {
    approve("external-proof");
    var custom = mock(ApprovalConditionPolicy.class);
    when(custom.version()).thenReturn("configured-v1");
    for (String profile : List.of("dev", "prod")) {
      receipts.clear();
      runner(profile)
          .withBean(ApprovalConditionPolicy.class, () -> custom)
          .run(
              context -> {
                var receipt =
                    satisfy(context.getBean(SeasonApprovalEvidence.class), "external:proof");
                assertThat(receipt.policyVersion()).isEqualTo("configured-v1");
              });
    }
    verify(custom, org.mockito.Mockito.times(2))
        .requireValid(any(), eq(plan.approvalConditions().get(0)), eq("external:proof"), eq(owner));
  }

  @Test
  void rejectsAttestationOtherPlanRevisionOrChecklistAndShowsExpectedReference() {
    approve("checklist:" + CHECK);
    runner("dev")
        .run(
            context -> {
              var service = context.getBean(SeasonApprovalEvidence.class);
              for (String evidence :
                  List.of(
                      "done",
                      "checklist:" + CHECK,
                      "checklist:" + UUID.randomUUID() + ":1:" + CHECK,
                      "checklist:" + plan.id() + ":2:" + CHECK,
                      "checklist:" + plan.id() + ":1:other")) {
                assertThatThrownBy(() -> satisfy(service, evidence))
                    .isInstanceOfSatisfying(
                        DomainValidationException.class,
                        failure ->
                            assertThat(failure.fieldErrors().get("evidenceReference"))
                                .anySatisfy(message -> assertThat(message).contains(reference())));
              }
            });
    assertThat(receipts).isEmpty();
    verifyNoInteractions(audit);
  }

  @Test
  void missingOrIncompleteNamedFactCannotSatisfyCondition() {
    approve("checklist:" + CHECK);
    runner("test")
        .run(
            context -> {
              var service = context.getBean(SeasonApprovalEvidence.class);
              for (List<ChecklistItem> facts :
                  List.of(
                      List.<ChecklistItem>of(),
                      List.of(new ChecklistItem(CHECK, false)),
                      List.of(new ChecklistItem("other", true)))) {
                plan.setReadinessChecklist(facts);
                assertThatThrownBy(() -> satisfy(service, reference()))
                    .isInstanceOf(DomainValidationException.class);
              }
            });
    assertThat(receipts).isEmpty();
    verifyNoInteractions(audit);
  }

  @Test
  void unsupportedRequirementIsNotReinterpretedAsChecklistEvidence() {
    for (String requirement :
        List.of("Verified receipt", "calibration", "checklist:", "checklist: ")) {
      var otherPlan = mock(SeasonPlan.class);
      when(otherPlan.id()).thenReturn(plan.id());
      when(otherPlan.materialRevision()).thenReturn(1L);
      when(otherPlan.status()).thenReturn(com.seasonplan.season.domain.SeasonPlanStatus.APPROVED);
      when(otherPlan.approvalConditions()).thenReturn(List.of(condition(requirement)));
      when(otherPlan.readinessChecklist()).thenReturn(plan.readinessChecklist());
      when(otherPlan.targetTerritories()).thenReturn(List.of());
      when(otherPlan.timeWindows()).thenReturn(List.of());
      when(otherPlan.naturalPhenomenonParameters()).thenReturn(Map.of());
      when(otherPlan.targetClimateMetrics()).thenReturn(Map.of());
      when(plans.findById(plan.id())).thenReturn(Optional.of(otherPlan));
      runner("dev")
          .run(
              context ->
                  assertThatThrownBy(
                          () -> satisfy(context.getBean(SeasonApprovalEvidence.class), reference()))
                      .isInstanceOfSatisfying(
                          DomainValidationException.class,
                          failure ->
                              assertThat(failure.fieldErrors().get("evidenceRequirement"))
                                  .anySatisfy(
                                      message -> assertThat(message).contains("checklist:<key>"))));
    }
    assertThat(receipts).isEmpty();
    verifyNoInteractions(audit);
  }

  @Test
  void approvalRevisionRoleAndConditionGuardsRemainMandatory() {
    approve("checklist:" + CHECK);
    runner("dev")
        .run(
            context -> {
              var service = context.getBean(SeasonApprovalEvidence.class);
              assertThatThrownBy(() -> service.satisfy(plan.id(), 99, "proof", reference(), owner))
                  .isInstanceOf(DomainValidationException.class);
              assertThatThrownBy(() -> service.satisfy(plan.id(), 1, "unknown", reference(), owner))
                  .isInstanceOf(DomainValidationException.class);
              var chief =
                  new CurrentActor(UUID.randomUUID(), "chief", Set.of(ActorRole.CHIEF_GUARDIAN));
              assertThatThrownBy(() -> service.satisfy(plan.id(), 1, "proof", reference(), chief))
                  .isInstanceOf(AccessDeniedForRoleException.class);
              when(plans.approvedAcceptance(plan.id(), 1)).thenReturn(Optional.empty());
              assertThatThrownBy(() -> satisfy(service, reference()))
                  .isInstanceOf(PlanningPolicyUnavailableException.class);
            });
    assertThat(receipts).isEmpty();
    verifyNoInteractions(audit);
  }

  @Test
  void replayCannotChangeActorOrReferenceAndOldApprovalReceiptsDoNotSatisfyNewApproval() {
    approve("checklist:" + CHECK);
    runner("dev")
        .run(
            context -> {
              var service = context.getBean(SeasonApprovalEvidence.class);
              satisfy(service, reference());
              assertThatThrownBy(() -> satisfy(service, "changed"))
                  .isInstanceOf(DomainValidationException.class);
              var other = new CurrentActor(UUID.randomUUID(), "other", owner.roles());
              assertThatThrownBy(() -> service.satisfy(plan.id(), 1, "proof", reference(), other))
                  .isInstanceOf(DomainValidationException.class);
              when(plans.approvedAcceptance(plan.id(), 1))
                  .thenReturn(Optional.of(acceptance(UUID.randomUUID())));
              assertThat(service.validConditions(plan.id())).isEmpty();
            });
    assertThat(receipts).hasSize(1);
  }

  private void approve(String requirement) {
    plan.submit("planner", NOW);
    plan.verify("chief", NOW);
    plan.approve("conditional", List.of(condition(requirement)), "chief", NOW);
  }

  private ApprovalCondition condition(String requirement) {
    return new ApprovalCondition(
        "proof", "Calibration proof", requirement, ActorRole.TALENT_COORDINATOR);
  }

  private PlanningAcceptance acceptance(UUID id) {
    return new PlanningAcceptance(
        plan.id(), 1, id, PlanningAcceptance.Stage.APPROVED, null, "test", "test", "chief", NOW);
  }

  private String reference() {
    return "checklist:" + plan.id() + ":1:" + CHECK;
  }

  private ConditionReceipt satisfy(SeasonApprovalEvidence service, String evidence) {
    return service.satisfy(plan.id(), 1, "proof", evidence, owner);
  }

  private ApplicationContextRunner runner(String... profiles) {
    var tx = mock(CommandTransaction.class);
    when(tx.execute(eq(plan.id()), any()))
        .thenAnswer(call -> ((Supplier<?>) call.getArgument(1)).get());
    return new ApplicationContextRunner()
        .withInitializer(context -> context.getEnvironment().setActiveProfiles(profiles))
        .withUserConfiguration(ApprovalEvidenceConfiguration.class)
        .withBean(SeasonPlanRepository.class, () -> plans)
        .withBean(ApprovalEvidenceStore.class, () -> store)
        .withBean(CommandTransaction.class, () -> tx)
        .withBean(ReferenceData.class, () -> mock(ReferenceData.class))
        .withBean(AuditTrail.class, () -> audit)
        .withBean(Clock.class, () -> Clock.fixed(NOW, ZoneOffset.UTC));
  }
}
