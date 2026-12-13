package com.seasonplan.lifecycle.infrastructure.fake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeClient;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeState;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeStore;
import com.seasonplan.pollen.adapter.out.fake.PersistentFakePollenTreeClient;
import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.pollen.application.port.PollenAmendmentClient;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class PersistentFakePollenTreeClientTest {
  private final SerializedStore store = new SerializedStore();
  private final UUID plan = UUID.randomUUID();

  private PollenTreeClient restart() {
    return new PersistentFakePollenTreeClient(new BigDecimal("10.005"), store);
  }

  @Test
  void restartRetainsCapacityRequestsDecisionsAndDetachedHistory() {
    var first = restart();
    UUID request = UUID.randomUUID();
    var original = first.requestReservation(plan, request, new BigDecimal("2.005"), "guardian");
    final var pending = first.requestReservation(plan, UUID.randomUUID(), 3, "guardian");
    var rejected = first.requestReservation(UUID.randomUUID(), UUID.randomUUID(), 1, "guardian");
    first.rejectReservation(rejected.id(), "not needed", "guardian");
    first.confirmReservation(original.id(), new BigDecimal("2.005"), "ok", "guardian");
    var capacity = first.capacity();

    var second = restart();
    assertThat(second.capacity()).isEqualTo(capacity);
    assertThat(second.lookupRequest(request).orElseThrow().id()).isEqualTo(original.id());
    assertThat(second.findLatestBySeasonPlanId(plan).orElseThrow().id()).isEqualTo(pending.id());
    assertThat(second.findAuthoritativeConfirmedBySeasonPlanId(plan).orElseThrow().id())
        .isEqualTo(original.id());
    assertThat(second.requestReservation(plan, request, new BigDecimal("2.0050"), "guardian").id())
        .isEqualTo(original.id());
    second.confirmReservation(original.id(), new BigDecimal("2.005"), "ok", "guardian");
    second.rejectReservation(rejected.id(), "not needed", "guardian");
    assertThatThrownBy(() -> second.requestReservation(plan, request, 2, "guardian"))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () -> second.requestReservation(plan, request, new BigDecimal("2.005"), "other"))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(() -> second.confirmReservation(original.id(), 2, "ok", "guardian"))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(() -> second.rejectReservation(rejected.id(), "changed", "guardian"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(second.capacity()).isEqualTo(capacity);
    assertThat(second.findById(rejected.id()).orElseThrow().status())
        .isEqualTo(PollenReservationStatus.REJECTED);
    second.findById(pending.id()).orElseThrow().reject("forged", "other");
    assertThat(restart().findById(pending.id()).orElseThrow().status())
        .isEqualTo(PollenReservationStatus.PENDING);
    assertThat(new PersistentFakePollenTreeClient(new BigDecimal("999"), store).capacity())
        .isEqualTo(capacity);
  }

  @Test
  void restartRetainsConfirmedAmendmentsRetirementAndOriginalReceipts() {
    var first = restart();
    final var retired = first.requestReservation(plan, UUID.randomUUID(), 1, "guardian");
    var original = first.requestReservation(plan, UUID.randomUUID(), 2, "guardian");
    first.confirmReservation(original.id(), 2, "original", "guardian");
    var amendment = first.amendmentClient().orElseThrow();
    var request =
        new PollenAmendmentClient.Request(
            UUID.randomUUID(),
            plan,
            original.id(),
            new BigDecimal("2"),
            new BigDecimal("3.005"),
            "increase",
            "guardian",
            AmendmentMode.ATOMIC_PENDING_REPLACEMENT,
            amendment.capabilities().version());
    var receipt = amendment.amend(request);
    var second = restart();
    var restored = second.amendmentClient().orElseThrow();
    assertThat(restored.lookup(request.providerOperationId())).contains(receipt);
    assertThat(restored.amend(request)).isEqualTo(receipt);
    assertThat(second.findAuthoritativeConfirmedBySeasonPlanId(plan).orElseThrow().id())
        .isEqualTo(original.id());
    assertThatThrownBy(() -> second.confirmReservation(retired.id(), 1, "late", "guardian"))
        .isInstanceOf(DomainValidationException.class);
    second.confirmReservation(
        receipt.agreement().id(), new BigDecimal("3.005"), "replacement", "guardian");
    var third = restart();
    assertThat(third.capacity().availableGrams()).isEqualByComparingTo("7");
    assertThat(third.capacity().version()).isEqualTo("capacity-2");
    assertThat(third.findById(original.id()).orElseThrow().confirmedAmount())
        .isEqualByComparingTo("2");
    assertThat(third.findAuthoritativeConfirmedBySeasonPlanId(plan).orElseThrow().id())
        .isEqualTo(receipt.agreement().id());
    assertThat(third.amendmentClient().orElseThrow().amend(request)).isEqualTo(receipt);
    var changed =
        new PollenAmendmentClient.Request(
            request.providerOperationId(),
            plan,
            original.id(),
            2,
            4,
            "increase",
            "guardian",
            request.mode(),
            request.capabilitiesVersion());
    assertThatThrownBy(() -> third.amendmentClient().orElseThrow().amend(changed))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void restartRetainsOriginalConsumptionReplaySnapshotsAcrossReplacementAndPlans() {
    var first = restart();
    var original = first.requestReservation(plan, UUID.randomUUID(), 2, "guardian");
    first.confirmReservation(original.id(), 2, "ok", "guardian");
    UUID event = UUID.randomUUID();
    final var consumed = first.recordConsumption(plan, event, new BigDecimal("0.125"));
    first.recordConsumption(plan, UUID.randomUUID(), new BigDecimal("0.250"));
    var second = restart();
    assertThat(second.summary(plan).orElseThrow().actualGrams()).isEqualByComparingTo("0.375");
    assertThat(second.summary(plan).orElseThrow().version()).isEqualTo("consumption-2");
    assertThat(second.recordConsumption(plan, event, new BigDecimal("0.1250"))).isEqualTo(consumed);
    assertThat(second.lookupConsumption(plan, event).receipt().snapshot())
        .isEqualTo(consumed.snapshot());
    assertThatThrownBy(() -> second.recordConsumption(plan, event, BigDecimal.ONE))
        .isInstanceOf(DomainValidationException.class);
    var replacement = second.requestReservation(plan, UUID.randomUUID(), 3, "guardian");
    second.confirmReservation(replacement.id(), 3, "new", "guardian");
    UUID otherPlan = UUID.randomUUID();
    var other = second.requestReservation(otherPlan, UUID.randomUUID(), 1, "guardian");
    second.confirmReservation(other.id(), 1, "ok", "guardian");
    second.recordConsumption(otherPlan, event, BigDecimal.ONE);
    var third = restart();
    assertThat(third.summary(plan).orElseThrow().actualGrams()).isEqualByComparingTo("0");
    assertThat(third.recordConsumption(plan, event, new BigDecimal("0.125"))).isEqualTo(consumed);
    assertThat(third.lookupConsumption(plan, UUID.randomUUID()).status())
        .isEqualTo(PollenTreeClient.EventLookupStatus.ABSENT);
    assertThat(third.summary(otherPlan).orElseThrow().actualGrams()).isEqualByComparingTo("1");
    assertThat(third.summary(plan).orElseThrow().version()).isEqualTo("consumption-3");
  }

  @Test
  void separateInstancesSerializeCapacityAndDuplicateConsumption() throws Exception {
    var first = restart();
    var second = restart();
    var one = first.requestReservation(plan, UUID.randomUUID(), 8, "guardian");
    var two = second.requestReservation(UUID.randomUUID(), UUID.randomUUID(), 8, "guardian");
    var executor = Executors.newFixedThreadPool(2);
    var start = new CountDownLatch(1);
    try {
      var attempts =
          List.of(
              executor.submit(() -> confirmAfter(start, first, one.id())),
              executor.submit(() -> confirmAfter(start, second, two.id())));
      start.countDown();
      assertThat(
              List.of(
                  attempts.get(0).get(5, TimeUnit.SECONDS),
                  attempts.get(1).get(5, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
      assertThat(restart().capacity().availableGrams()).isEqualByComparingTo("2.005");
      UUID winningPlan =
          restart().findById(one.id()).orElseThrow().status() == PollenReservationStatus.CONFIRMED
              ? plan
              : two.seasonPlanId();
      UUID event = UUID.randomUUID();
      var a = executor.submit(() -> first.recordConsumption(winningPlan, event, BigDecimal.ONE));
      var b = executor.submit(() -> second.recordConsumption(winningPlan, event, BigDecimal.ONE));
      assertThat(a.get(5, TimeUnit.SECONDS)).isEqualTo(b.get(5, TimeUnit.SECONDS));
      assertThat(restart().summary(winningPlan).orElseThrow().actualGrams())
          .isEqualByComparingTo("1");
      assertThat(restart().summary(winningPlan).orElseThrow().version()).isEqualTo("consumption-1");
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void restartPreservesCreationOrderWhenOlderDraftConfirmsLater() {
    var first = restart();
    var older = first.requestReservation(plan, UUID.randomUUID(), 1, "guardian");
    var newer = first.requestReservation(plan, UUID.randomUUID(), 2, "guardian");
    first.confirmReservation(newer.id(), 2, "newer", "guardian");
    restart().confirmReservation(older.id(), 1, "older", "guardian");
    assertThat(restart().findAuthoritativeConfirmedBySeasonPlanId(plan).orElseThrow().id())
        .isEqualTo(newer.id());
    assertThat(restart().capacity().availableGrams()).isEqualByComparingTo("8.005");
  }

  @Test
  void lostResponseAfterCommitCanBeReconciledAndReplayedAfterRestart() {
    var first = restart();
    var reservation = first.requestReservation(plan, UUID.randomUUID(), 2, "guardian");
    first.confirmReservation(reservation.id(), 2, "ok", "guardian");
    UUID event = UUID.randomUUID();
    store.loseResponse = true;
    assertThatThrownBy(() -> first.recordConsumption(plan, event, new BigDecimal("0.125")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("simulated lost response");
    var second = restart();
    var evidence = second.lookupConsumption(plan, event).receipt();
    assertThat(evidence.actualGrams()).isEqualByComparingTo("0.125");
    assertThat(second.recordConsumption(plan, event, new BigDecimal("0.125")).snapshot())
        .isEqualTo(evidence.snapshot());
    assertThat(second.summary(plan).orElseThrow().version()).isEqualTo("consumption-1");
  }

  @Test
  void failedStoreCommitLeavesNoProviderMutationAndRetryCanApplyOnce() {
    var first = restart();
    UUID request = UUID.randomUUID();
    store.failCommit = true;
    assertThatThrownBy(() -> first.requestReservation(plan, request, 2, "guardian"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(restart().lookupRequest(request)).isEmpty();
    var reservation = restart().requestReservation(plan, request, 2, "guardian");
    store.failCommit = true;
    assertThatThrownBy(() -> first.confirmReservation(reservation.id(), 2, "ok", "guardian"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(restart().findById(reservation.id()).orElseThrow().status())
        .isEqualTo(PollenReservationStatus.PENDING);
    assertThat(restart().capacity().version()).isEqualTo("capacity-0");
    restart().confirmReservation(reservation.id(), 2, "ok", "guardian");
    UUID event = UUID.randomUUID();
    store.failCommit = true;
    assertThatThrownBy(() -> first.recordConsumption(plan, event, BigDecimal.ONE))
        .isInstanceOf(IllegalStateException.class);
    assertThat(restart().lookupConsumption(plan, event).status())
        .isEqualTo(PollenTreeClient.EventLookupStatus.ABSENT);
    assertThat(restart().recordConsumption(plan, event, BigDecimal.ONE).version())
        .isEqualTo("consumption-1");
  }

  private boolean confirmAfter(CountDownLatch start, PollenTreeClient client, UUID reservation)
      throws Exception {
    start.await();
    try {
      client.confirmReservation(reservation, 8, "ok", "guardian");
      return true;
    } catch (DomainValidationException denied) {
      return false;
    }
  }

  /**
   * A transaction test double: no database, no application receipts, no retained engine instance.
   */
  private static final class SerializedStore implements FakePollenTreeStore {
    private final ObjectMapper mapper = new ObjectMapper();
    private String committed;
    private boolean failCommit;
    private boolean loseResponse;

    @Override
    public synchronized void initialize(BigDecimal initialCapacity) {
      if (committed == null) {
        try {
          committed =
              mapper.writeValueAsString(new FakePollenTreeClient(initialCapacity).snapshotState());
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
          throw new IllegalArgumentException(error);
        }
      }
    }

    @Override
    public synchronized <T> T read(Function<FakePollenTreeClient, T> operation) {
      try {
        return operation.apply(
            new FakePollenTreeClient(mapper.readValue(committed, FakePollenTreeState.class)));
      } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
        throw new IllegalArgumentException(error);
      }
    }

    @Override
    public synchronized <T> T transact(Function<FakePollenTreeClient, T> operation) {
      try {
        var engine =
            new FakePollenTreeClient(mapper.readValue(committed, FakePollenTreeState.class));
        final T result = operation.apply(engine);
        String updated = mapper.writeValueAsString(engine.snapshotState());
        if (failCommit) {
          failCommit = false;
          throw new IllegalStateException("simulated commit failure");
        }
        committed = updated;
        if (loseResponse) {
          loseResponse = false;
          throw new IllegalStateException("simulated lost response");
        }
        return result;
      } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
        throw new IllegalArgumentException(error);
      }
    }
  }
}
