package com.seasonplan.season.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.adapter.out.fake.InMemorySeasonPlanRepository;
import com.seasonplan.season.api.OperationalSeasonControl.Command;
import com.seasonplan.season.api.OperationalSeasonControl.Decision;
import com.seasonplan.season.api.OperationalSeasonControl.Evidence;
import com.seasonplan.season.api.OperationalSeasonControl.Kind;
import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import com.seasonplan.season.api.OperationalSeasonControl.Ritual;
import com.seasonplan.season.application.port.OperationalSeasonReceipts;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OperationalSeasonControlTest {
  @Test
  void legacyOperationalTransitionsRejectWithoutChangingThePlan() {
    var store = new InMemorySeasonPlanRepository();
    var draft = com.seasonplan.lifecycle.service.SeasonPlanTestFixture.validPlanDraft("author");
    var now = Clock.systemUTC();
    var created =
        com.seasonplan.season.domain.SeasonPlan.createDraft(
            UUID.randomUUID(),
            draft.seasonType(),
            draft.targetTerritories(),
            draft.timeWindows(),
            draft.naturalPhenomenonParameters(),
            draft.targetClimateMetrics(),
            List.of(),
            "author",
            now.instant());
    created.submit("author", now.instant());
    created.verify("author", now.instant());
    created.approve("ok", "author", now.instant());
    created.markRitualReady("author", now.instant());
    UUID ritualId = UUID.randomUUID();
    created.activate(
        new com.seasonplan.season.api.SeasonLifecycle.RitualEvidence(ritualId, created.id(), true),
        "author",
        now.instant());
    var plan = store.save(created);
    var token = store.findById(plan.id()).orElseThrow().editVersion();
    var receipts =
        new OperationalSeasonReceipts() {
          final Map<UUID, Receipt> values = new HashMap<>();

          public Optional<Receipt> find(UUID id) {
            return Optional.ofNullable(values.get(id));
          }

          public void insert(Receipt receipt) {
            values.put(receipt.command().operationId(), receipt);
          }
        };
    var actor = new CurrentActor(UUID.randomUUID(), "operator", Set.of());
    var evidence =
        new Evidence(
            List.of(),
            List.of(),
            List.of(),
            List.of(new Ritual(ritualId, "SUCCESS", now.instant())),
            null);
    var observed = new java.util.concurrent.atomic.AtomicReference<>(evidence);
    var service =
        new OperationalSeasonControlService(
            store,
            receipts,
            new com.seasonplan.lifecycle.service.DirectTestTransaction(),
            (id, kind) -> observed.get(),
            (command, season, facts, user, at, stabilization) ->
                new Decision(true, "approved-test-v1", "test-evidence"),
            mock(AuditTrail.class),
            now);
    var check =
        new Command(
            UUID.randomUUID(), plan.id(), token, Kind.STABILIZE, "review measurements", null);
    var wrong =
        new Command(
            UUID.randomUUID(),
            plan.id(),
            token,
            Kind.RECOVER_TO_ACTIVE,
            "restore",
            UUID.randomUUID());
    assertThatThrownBy(() -> service.execute(wrong, actor))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(() -> service.execute(check, actor))
        .isInstanceOf(DomainValidationException.class);
    assertThat(store.findById(plan.id()).orElseThrow().status()).isEqualTo(SeasonPlanStatus.ACTIVE);
    assertThat(store.findById(plan.id()).orElseThrow().editVersion()).isEqualTo(token);
  }
}
