package com.seasonplan.pollen.adapter.out.fake;

import com.seasonplan.pollen.application.port.PollenAmendmentClient;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenReservation;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Temporary educational provider, not a production Tree integration. Only mutations use independent
 * provider transactions; no process-local cache or application receipt becomes authority.
 */
public final class PersistentFakePollenTreeClient implements PollenTreeClient {
  private final FakePollenTreeStore store;

  /** Configured capacity bootstraps an empty store only; restarts retain provider stock. */
  public PersistentFakePollenTreeClient(BigDecimal initialCapacity, FakePollenTreeStore store) {
    Objects.requireNonNull(initialCapacity);
    if (initialCapacity.signum() < 0) {
      throw new IllegalArgumentException("capacity must not be negative");
    }
    this.store = Objects.requireNonNull(store);
    store.initialize(initialCapacity);
  }

  private <T> T transact(Function<FakePollenTreeClient, T> operation) {
    return store.transact(operation);
  }

  @Override
  public Optional<PollenAmendmentClient> amendmentClient() {
    return Optional.of(
        new PollenAmendmentClient() {
          @Override
          public Capabilities capabilities() {
            return store.read(engine -> engine.amendmentClient().orElseThrow().capabilities());
          }

          @Override
          public Receipt amend(Request request) {
            return transact(engine -> engine.amendmentClient().orElseThrow().amend(request));
          }

          @Override
          public Optional<Receipt> lookup(UUID id) {
            return store.read(engine -> engine.amendmentClient().orElseThrow().lookup(id));
          }
        });
  }

  @Override
  public PollenCapacity capacity() {
    return store.read(FakePollenTreeClient::capacity);
  }

  @Override
  public Optional<PollenReservation> findById(UUID reservationId) {
    return store.read(engine -> engine.findById(reservationId));
  }

  @Override
  public Optional<PollenReservation> findLatestBySeasonPlanId(UUID seasonPlanId) {
    return store.read(engine -> engine.findLatestBySeasonPlanId(seasonPlanId));
  }

  @Override
  public Optional<PollenReservation> findAuthoritativeConfirmedBySeasonPlanId(UUID seasonPlanId) {
    return store.read(engine -> engine.findAuthoritativeConfirmedBySeasonPlanId(seasonPlanId));
  }

  @Override
  public Optional<CancellationClearance> draftDeletionClearance(UUID planId) {
    return store.read(engine -> engine.draftDeletionClearance(planId));
  }

  @Override
  public Optional<PollenReservation> lookupRequest(UUID providerRequestId) {
    return store.read(engine -> engine.lookupRequest(providerRequestId));
  }

  @Override
  public PollenReservation requestReservation(
      UUID planId, UUID requestId, int amount, String actorId) {
    return requestReservation(planId, requestId, BigDecimal.valueOf(amount), actorId);
  }

  @Override
  public PollenReservation requestReservation(
      UUID planId, UUID requestId, BigDecimal amount, String actorId) {
    return transact(engine -> engine.requestReservation(planId, requestId, amount, actorId));
  }

  @Override
  public PollenReservation confirmReservation(UUID id, int amount, String comment, String actorId) {
    return confirmReservation(id, BigDecimal.valueOf(amount), comment, actorId);
  }

  @Override
  public PollenReservation confirmReservation(
      UUID id, BigDecimal amount, String comment, String actorId) {
    return transact(engine -> engine.confirmReservation(id, amount, comment, actorId));
  }

  @Override
  public PollenReservation rejectReservation(UUID id, String comment, String actorId) {
    return transact(engine -> engine.rejectReservation(id, comment, actorId));
  }

  @Override
  public Optional<Summary> summary(UUID planId) {
    return store.read(engine -> engine.summary(planId));
  }

  @Override
  public EventLookup lookupConsumption(UUID planId, UUID eventId) {
    return store.read(engine -> engine.lookupConsumption(planId, eventId));
  }

  @Override
  public Summary recordConsumption(UUID planId, UUID clientEventId, BigDecimal grams) {
    return transact(engine -> engine.recordConsumption(planId, clientEventId, grams));
  }
}
