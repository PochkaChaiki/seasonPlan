package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PollenFundingRevisionTest {
  @Test
  void pendingReplacementBlocksApprovalAndRejectedReplacementLeavesVerifiedPlan() {
    var f = SeasonPlanTestFixture.create();
    var plans = f.seasonPlanService();
    var pollen = f.pollenService();
    var plan =
        plans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner"), ActorRole.FAIRY_PLANNER, "planner");
    plans.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var first = pollen.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "guardian");
    pollen.confirmReservation(first.id(), 100, "original", ActorRole.POLLEN_GUARDIAN, "guardian");
    plans.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    var replacement =
        pollen.requestReservation(
            plan.id(), java.util.UUID.randomUUID(), 120, ActorRole.POLLEN_GUARDIAN, "guardian");
    assertThat(plans.calculateChecklist(plan.id())).containsKey("pollen-confirmed");
    assertThatThrownBy(() -> plans.approve(plan.id(), "pending", ActorRole.CHIEF_GUARDIAN, "chief"))
        .isInstanceOf(DomainValidationException.class);
    pollen.rejectReservation(replacement.id(), "not needed", ActorRole.POLLEN_GUARDIAN, "guardian");
    assertThat(plans.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
  }

  @Test
  void oldConfirmationCannotApproveEditedMaterialAndNewConfirmationRestoresEligibility() {
    var f = SeasonPlanTestFixture.create();
    var plans = f.seasonPlanService();
    var pollen = f.pollenService();
    var plan =
        plans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner"), ActorRole.FAIRY_PLANNER, "planner");
    plans.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var old = pollen.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "guardian");
    pollen.confirmReservation(old.id(), 100, "ok", ActorRole.POLLEN_GUARDIAN, "guardian");
    plans.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    var returned =
        plans.returnForRevision(plan.id(), "change climate", ActorRole.CHIEF_GUARDIAN, "chief");
    var edited = SeasonPlanTestFixture.validPlanDraft("planner");
    edited.setTargetClimateMetrics(
        Map.of("temperature", 19.0, "humidity", 60.0, "pollen_density", 1.0));
    plans.updateDraft(
        plan.id(), returned.editVersion(), edited, ActorRole.FAIRY_PLANNER, "planner");
    plans.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    plans.verify(plan.id(), ActorRole.CHIEF_GUARDIAN, "chief");
    assertThatThrownBy(
            () -> plans.approve(plan.id(), "old funds", ActorRole.CHIEF_GUARDIAN, "chief"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(plans.get(plan.id()).status()).isEqualTo(SeasonPlanStatus.VERIFIED);
    assertThat(plans.calculateChecklist(plan.id())).containsKey("pollen-confirmed");
    var current = pollen.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "guardian");
    pollen.confirmReservation(current.id(), 100, "current", ActorRole.POLLEN_GUARDIAN, "guardian");
    assertThat(plans.calculateChecklist(plan.id())).doesNotContainKey("pollen-confirmed");
    assertThat(
            plans.approve(plan.id(), "current funds", ActorRole.CHIEF_GUARDIAN, "chief").status())
        .isEqualTo(SeasonPlanStatus.APPROVED);
  }
}
