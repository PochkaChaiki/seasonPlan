package com.seasonplan.pollen.adapter.out.fake;

import com.seasonplan.pollen.application.port.PollenIntentRepository;
import com.seasonplan.pollen.domain.ConsumptionIntent;
import com.seasonplan.pollen.domain.PollenIntent;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.pollen.domain.ReservationBinding;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Deterministic test store. Production uses PostgreSQL; records contain no mutable owner aliases.
 */
public final class InMemoryPollenIntentRepository implements PollenIntentRepository {
  private final Map<UUID, ConsumptionIntent> consumption = new LinkedHashMap<>();

  @Override
  public synchronized ConsumptionClaim insertConsumption(ConsumptionIntent intent) {
    var old = consumption.putIfAbsent(intent.id(), intent);
    return new ConsumptionClaim(old == null, old == null ? intent : old);
  }

  @Override
  public synchronized Optional<ConsumptionIntent> findConsumption(UUID id) {
    return Optional.ofNullable(consumption.get(id));
  }

  @Override
  public synchronized void updateConsumption(ConsumptionIntent value) {
    var old = Objects.requireNonNull(consumption.get(value.id()));
    old.requireSame(value.planId(), value.amount(), value.actorId());
    if (old.receipt() != null && !old.receipt().equals(value.receipt())) {
      throw new IllegalStateException("known receipt changed");
    }
    consumption.put(value.id(), value);
  }

  @Override
  public synchronized Optional<UUID> unresolvedConsumption(UUID planId) {
    return consumption.values().stream()
        .filter(i -> i.planId().equals(planId) && i.unresolved())
        .map(ConsumptionIntent::id)
        .findFirst();
  }

  private final Map<UUID, PollenIntent> intents = new LinkedHashMap<>();
  private final Map<UUID, ReservationBinding> bindings = new HashMap<>();

  @Override
  public synchronized Claim insert(PollenIntent intent) {
    PollenIntent old = intents.putIfAbsent(intent.id(), intent);
    return new Claim(old == null, old == null ? intent : old);
  }

  @Override
  public synchronized Optional<PollenIntent> find(UUID id) {
    return Optional.ofNullable(intents.get(id));
  }

  @Override
  public synchronized void update(PollenIntent intent) {
    var old = Objects.requireNonNull(intents.get(intent.id()));
    if (!old.payload().equals(intent.payload())
        || !old.createdAt().equals(intent.createdAt())
        || old.receipt() != null && !old.receipt().equals(intent.receipt())) {
      throw new IllegalStateException("immutable pollen intent changed");
    }
    intents.put(intent.id(), intent);
  }

  @Override
  public synchronized Optional<ReservationBinding> binding(UUID id) {
    return Optional.ofNullable(bindings.get(id));
  }

  @Override
  public synchronized void bind(ReservationBinding binding) {
    binding.requireRequestEvidence(find(binding.requestOperationId()).orElseThrow());
    var old = bindings.putIfAbsent(binding.reservationId(), binding);
    if (old != null && !old.equals(binding)) {
      throw new IllegalStateException("reservation binding cannot change");
    }
  }

  @Override
  public synchronized Optional<UUID> unresolvedOperation(UUID planId) {
    return intents.values().stream()
        .filter(intent -> intent.payload().planId().equals(planId) && intent.unresolved())
        .map(PollenIntent::id)
        .findFirst();
  }

  @Override
  public synchronized Optional<ReservationBinding> latestBinding(
      UUID planId, long materialRevision) {
    var candidates =
        bindings.values().stream()
            .filter(
                binding ->
                    binding.planId().equals(planId)
                        && binding.materialRevision() == materialRevision)
            .filter(
                binding ->
                    intents.get(binding.requestOperationId()).state() == PollenIntent.State.APPLIED)
            .sorted(
                Comparator.comparing(
                        (ReservationBinding binding) ->
                            intents.get(binding.requestOperationId()).createdAt())
                    .reversed())
            .limit(2)
            .toList();
    if (candidates.isEmpty()
        || (candidates.size() == 2
            && intents
                .get(candidates.get(0).requestOperationId())
                .createdAt()
                .equals(intents.get(candidates.get(1).requestOperationId()).createdAt()))) {
      return Optional.empty();
    }
    return Optional.of(candidates.get(0));
  }

  @Override
  public synchronized boolean hasOtherPossibleFunding(
      UUID planId, long materialRevision, UUID rejectedReservationId) {
    return intents.values().stream()
        .filter(
            intent ->
                intent.state() == PollenIntent.State.APPLIED
                    && intent.payload().planId().equals(planId)
                    && intent.payload().materialRevision() == materialRevision
                    && intent.receipt().status() == PollenReservationStatus.CONFIRMED
                    && !intent.receipt().id().equals(rejectedReservationId))
        .map(intent -> bindings.get(intent.receipt().id()))
        .filter(Objects::nonNull)
        .anyMatch(
            binding ->
                binding.materialRevision() == materialRevision
                    && !superseded(binding.reservationId()));
  }

  @Override
  public synchronized boolean superseded(UUID reservationId) {
    return intents.values().stream()
        .anyMatch(
            intent ->
                intent.receipt() != null
                    && intent.payload().kind() == PollenIntent.Kind.AMEND
                    && reservationId.equals(intent.payload().reservationId())
                    && intent.payload().amendment().mode()
                        == com.seasonplan.pollen.api.PollenResources.AmendmentMode
                            .ATOMIC_PENDING_REPLACEMENT);
  }
}
