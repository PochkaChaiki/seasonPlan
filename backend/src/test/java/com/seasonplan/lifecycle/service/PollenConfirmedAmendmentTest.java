package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.application.EducationalPollenAmendmentPolicy;
import com.seasonplan.pollen.application.PollenResourcesService;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PollenConfirmedAmendmentTest {
  @Test
  void onlyCurrentBoundConfirmedAgreementAndAuthorizedActorCanAmend() {
    var f = SeasonPlanTestFixture.create();
    var plans = f.seasonPlanService();
    var pollen = f.pollenService();
    var plan =
        plans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner"), ActorRole.FAIRY_PLANNER, "planner");
    plans.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var original = pollen.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "guardian");
    pollen.confirmReservation(
        original.id(), 100, "original", ActorRole.POLLEN_GUARDIAN, "guardian");
    pollen.requestReservation(
        plan.id(), UUID.randomUUID(), 110, ActorRole.POLLEN_GUARDIAN, "guardian");
    var resources =
        new PollenResourcesService(
            pollen,
            null,
            null,
            null,
            new EducationalPollenAmendmentPolicy(),
            null,
            null,
            null,
            null);
    var command = new Amend(UUID.randomUUID(), plan.id(), original.id(), 120, "increase");
    var guardian =
        new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.POLLEN_GUARDIAN));
    var planner = new CurrentActor(UUID.randomUUID(), "planner", Set.of(ActorRole.FAIRY_PLANNER));
    assertThatThrownBy(() -> resources.amend(command, planner))
        .isInstanceOf(com.seasonplan.identity.api.AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> resources.amend(command, guardian))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                resources.amend(
                    new Amend(UUID.randomUUID(), plan.id(), UUID.randomUUID(), 120, "unbound"),
                    guardian))
        .isInstanceOf(com.seasonplan.shared.application.NotFoundException.class);
  }

  @Test
  void journalReplaysConfirmedReplacementAndRejectsChangedOrStaleCommands() {
    var f = SeasonPlanTestFixture.create();
    var plans = f.seasonPlanService();
    var pollen = f.pollenService();
    var plan =
        plans.createDraft(
            SeasonPlanTestFixture.validPlanDraft("planner"), ActorRole.FAIRY_PLANNER, "planner");
    plans.submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var original = pollen.requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "guardian");
    pollen.confirmReservation(
        original.id(), 100, "original", ActorRole.POLLEN_GUARDIAN, "guardian");
    var actor = new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.POLLEN_GUARDIAN));
    var resources =
        new PollenResourcesService(
            pollen,
            null,
            null,
            null,
            new EducationalPollenAmendmentPolicy(),
            null,
            null,
            null,
            null);
    var command = new Amend(UUID.randomUUID(), plan.id(), original.id(), 120, "increase");
    var result = resources.amend(command, actor);
    assertThat(resources.amend(command, actor)).isEqualTo(result);
    assertThat(result.operation().policyVersion()).isEqualTo("educational-pollen-amendment-v1");
    assertThat(result.operation().capabilityVersion())
        .isEqualTo("educational-atomic-replacement-v1");
    assertThat(result.reservation().status()).isEqualTo(PollenReservationStatus.PENDING);
    assertThat(pollen.findAuthoritativeConfirmedBySeasonPlanId(plan.id()).orElseThrow().id())
        .isEqualTo(original.id());
    assertThatThrownBy(
            () ->
                resources.amend(
                    new Amend(command.operationId(), plan.id(), original.id(), 121, "increase"),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                resources.amend(
                    new Amend(UUID.randomUUID(), plan.id(), original.id(), 130, "stale"), actor))
        .isInstanceOf(DomainValidationException.class);
    pollen.confirmReservation(
        result.reservation().id(), 120, "new", ActorRole.POLLEN_GUARDIAN, "guardian");
    assertThat(pollen.findAuthoritativeConfirmedBySeasonPlanId(plan.id()).orElseThrow().id())
        .isEqualTo(result.reservation().id());
    assertThat(pollen.get(original.id()).status()).isEqualTo(PollenReservationStatus.CONFIRMED);
  }
}
