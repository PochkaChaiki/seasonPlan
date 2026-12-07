package com.seasonplan.season.application;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.adapter.out.fake.InMemorySeasonPlanRepository;
import com.seasonplan.season.api.OperationalSeasonControl.*;
import com.seasonplan.season.application.port.OperationalSeasonReceipts;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperationalSeasonControlTest {
    @Test void recoveryRequiresMatchingStabilizationAndDoesNotReevaluateAnExactReplay() {
        var store = new InMemorySeasonPlanRepository();
        var draft = com.seasonplan.lifecycle.service.SeasonPlanTestFixture.validPlanDraft("author");
        var now = Clock.systemUTC();
        var created = com.seasonplan.season.domain.SeasonPlan.createDraft(UUID.randomUUID(), draft.seasonType(), draft.targetTerritories(),
                draft.timeWindows(), draft.naturalPhenomenonParameters(), draft.targetClimateMetrics(), List.of(), "author", now.instant());
        created.submit("author", now.instant());
        created.verify("author", now.instant());
        created.approve("ok", "author", now.instant());
        created.markRitualReady("author", now.instant());
        UUID ritualId = UUID.randomUUID();
        created.activate(new com.seasonplan.season.api.SeasonLifecycle.RitualEvidence(ritualId, created.id(), true), "author", now.instant());
        var plan = store.save(created);
        new SeasonLifecycleService(store, new com.seasonplan.lifecycle.service.DirectTestTransaction(), mock(AuditTrail.class), now)
                .enterEmergency(plan.id(), "monitor");
        var token = store.findById(plan.id()).orElseThrow().editVersion();
        var receipts = new OperationalSeasonReceipts() {
            final Map<UUID, Receipt> values = new HashMap<>();
            public Optional<Receipt> find(UUID id) { return Optional.ofNullable(values.get(id)); }
            public void insert(Receipt receipt) { values.put(receipt.command().operationId(), receipt); }
        };
        var actor = new CurrentActor(UUID.randomUUID(), "operator", Set.of());
        var evidence = new Evidence(List.of(), List.of(), List.of(), List.of(new Ritual(ritualId, "SUCCESS", now.instant())), null);
        var observed = new java.util.concurrent.atomic.AtomicReference<>(evidence);
        var service = new OperationalSeasonControlService(store, receipts, new com.seasonplan.lifecycle.service.DirectTestTransaction(),
                (id, kind) -> observed.get(), (command, season, facts, user, at, stabilization) -> new Decision(true, "approved-test-v1", "test-evidence"),
                mock(AuditTrail.class), now);
        var check = new Command(UUID.randomUUID(), plan.id(), token, Kind.STABILIZE, "review measurements", null);
        var wrong = new Command(UUID.randomUUID(), plan.id(), token, Kind.RECOVER_TO_ACTIVE, "restore", UUID.randomUUID());
        assertThatThrownBy(() -> service.execute(wrong, actor)).isInstanceOf(DomainValidationException.class);
        var verified = service.execute(check, actor);
        assertThat(verified.after()).isEqualTo(SeasonPlanStatus.EMERGENCY);
        var recovery = new Command(UUID.randomUUID(), plan.id(), token, Kind.RECOVER_TO_ACTIVE, "restore", check.operationId());
        observed.set(new Evidence(evidence.readings(), List.of(new Incident(UUID.randomUUID(), "RITUAL", "CRITICAL", "OPEN", true, "new", "consequence")),
                evidence.corrections(), evidence.rituals(), null));
        assertThatThrownBy(() -> service.execute(recovery, actor)).isInstanceOf(DomainValidationException.class);
        observed.set(new Evidence(evidence.readings(), List.of(new Incident(UUID.randomUUID(), "RITUAL", "HIGH", "RESOLVED", false, "new", "consequence")),
                evidence.corrections(), evidence.rituals(), null));
        assertThatThrownBy(() -> service.execute(recovery, actor)).isInstanceOf(DomainValidationException.class);
        observed.set(evidence);
        var result = service.execute(recovery, actor);
        assertThat(result.after()).isEqualTo(SeasonPlanStatus.ACTIVE);
        assertThat(service.execute(recovery, actor)).isEqualTo(result);
        assertThatThrownBy(() -> service.execute(recovery, new CurrentActor(UUID.randomUUID(), "other", Set.of())))
                .isInstanceOf(DomainValidationException.class);
    }
}
