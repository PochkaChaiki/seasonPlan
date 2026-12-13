package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeClient;
import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.application.EducationalPollenAmendmentPolicy;
import com.seasonplan.pollen.application.PollenOperationsFacade;
import com.seasonplan.pollen.application.PollenResourcesService;
import com.seasonplan.pollen.application.port.PollenProviderRejectedException;
import com.seasonplan.pollen.domain.PollenConsumptionPolicy;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PollenReservationDecimalFlowTest {
  @Test
  void requestConfirmationAndReplacementPreserveMilligramsWithoutChangingTerminalEvidence() {
    var f = SeasonPlanTestFixture.create();
    var plan =
        f.seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft("planner"),
                ActorRole.FAIRY_PLANNER,
                "planner");
    f.seasonPlanService().submitForApproval(plan.id(), ActorRole.FAIRY_PLANNER, "planner");
    var pollen = f.pollenService();
    var facade = new PollenOperationsFacade(pollen);
    var actor = new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.POLLEN_GUARDIAN));
    var original =
        facade.requestReservation(
            plan.id(),
            new BigDecimal("1.001"),
            ActorRole.POLLEN_GUARDIAN,
            actor.userId().toString());
    assertThat(
            facade.requestReservation(
                plan.id(),
                new BigDecimal("1.0010"),
                ActorRole.POLLEN_GUARDIAN,
                actor.userId().toString()))
        .isEqualTo(original);
    var confirmed =
        facade.confirmReservation(
            original.id(),
            new BigDecimal("1.001"),
            "original",
            ActorRole.POLLEN_GUARDIAN,
            actor.userId().toString());
    assertThat(confirmed.confirmedAmount()).isEqualByComparingTo("1.001");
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
    var key = UUID.randomUUID();
    var amended =
        resources.amend(
            new Amend(key, plan.id(), original.id(), new BigDecimal("1.002"), "increase"), actor);
    assertThat(
            resources.amend(
                new Amend(key, plan.id(), original.id(), new BigDecimal("1.0020"), "increase"),
                actor))
        .isEqualTo(amended);
    assertThat(amended.reservation().requestedAmount()).isEqualByComparingTo("1.002");
    assertThat(amended.reservation().status()).isEqualTo(PollenReservationStatus.PENDING);
    assertThat(facade.get(original.id())).isEqualTo(confirmed);
    assertThat(facade.findAuthoritativeConfirmedBySeasonPlanId(plan.id()).orElseThrow().id())
        .isEqualTo(original.id());
    facade.confirmReservation(
        amended.reservation().id(),
        new BigDecimal("1.002"),
        "replacement",
        ActorRole.POLLEN_GUARDIAN,
        actor.userId().toString());
    assertThat(facade.usage(plan.id()).orElseThrow().confirmedGrams())
        .isEqualByComparingTo("1.002");
    assertThat(facade.capacity().availableGrams()).isEqualByComparingTo("9998.998");
    assertThat(facade.get(original.id())).isEqualTo(confirmed);
  }

  @Test
  void noKeyWholeGramRequestKeepsHistoricalOperationIdAndAcceptsDecimalReplay() {
    var f = SeasonPlanTestFixture.create();
    var plan =
        f.seasonPlanService()
            .createDraft(
                SeasonPlanTestFixture.validPlanDraft("planner"),
                ActorRole.FAIRY_PLANNER,
                "planner");
    var first =
        f.pollenService().requestReservation(plan.id(), 100, ActorRole.POLLEN_GUARDIAN, "guardian");
    var key =
        named("legacy-request:" + plan.id() + ":" + plan.materialRevision() + ":100:guardian");
    var operation = named("pollen-operation:REQUEST:" + key);
    assertThat(
            f.pollenService()
                .reconcileOperation(operation, ActorRole.POLLEN_GUARDIAN, "guardian")
                .id())
        .isEqualTo(first.id());
    assertThat(
            f.pollenService()
                .requestReservation(
                    plan.id(), new BigDecimal("100.000"), ActorRole.POLLEN_GUARDIAN, "guardian")
                .id())
        .isEqualTo(first.id());
  }

  @Test
  void fakeUsesExactSharedCapacityAndThresholdsForFractionalAgreements() {
    var tree = new FakePollenTreeClient(new BigDecimal("1.002"));
    var plan = UUID.randomUUID();
    var key = UUID.randomUUID();
    var original = tree.requestReservation(plan, key, new BigDecimal("1.001"), "guardian");
    assertThat(tree.requestReservation(plan, key, new BigDecimal("1.0010"), "guardian").id())
        .isEqualTo(original.id());
    tree.confirmReservation(original.id(), new BigDecimal("1.001"), "ok", "guardian");
    tree.confirmReservation(original.id(), new BigDecimal("1.0010"), "ok", "guardian");
    assertThat(tree.capacity().availableGrams()).isEqualByComparingTo("0.001");
    assertThatThrownBy(
            () ->
                tree.requestReservation(
                    UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("0.002"), "guardian"))
        .isInstanceOf(PollenProviderRejectedException.class);
    var second =
        tree.requestReservation(
            UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("0.001"), "guardian");
    tree.confirmReservation(second.id(), new BigDecimal("0.001"), "ok", "guardian");
    assertThat(tree.capacity().availableGrams()).isEqualByComparingTo("0");
    var summary = tree.recordConsumption(plan, UUID.randomUUID(), new BigDecimal("0.801"));
    assertThat(summary.confirmedGrams()).isEqualByComparingTo("1.001");
    assertThat(PollenConsumptionPolicy.warnings(summary.snapshot()))
        .extracting(PollenConsumptionPolicy.Warning::threshold)
        .containsExactly("80");
    var event = UUID.randomUUID();
    summary = tree.recordConsumption(plan, event, new BigDecimal("0.200"));
    assertThat(PollenConsumptionPolicy.warnings(summary.snapshot()))
        .extracting(PollenConsumptionPolicy.Warning::threshold)
        .containsExactly("80", "100");
    tree.recordConsumption(plan, UUID.randomUUID(), new BigDecimal("0.001"));
    assertThat(tree.recordConsumption(plan, event, new BigDecimal("0.200"))).isEqualTo(summary);
    assertThat(PollenConsumptionPolicy.warnings(tree.summary(plan).orElseThrow().snapshot()))
        .extracting(PollenConsumptionPolicy.Warning::threshold)
        .containsExactly("80", "100", "OVER_100");
  }

  private static UUID named(String value) {
    return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
  }
}
