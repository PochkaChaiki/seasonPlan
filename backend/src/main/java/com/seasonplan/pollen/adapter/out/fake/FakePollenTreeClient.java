package com.seasonplan.pollen.adapter.out.fake;

import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.application.port.PollenAmendmentClient;
import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.pollen.domain.ReservationReceipt;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.pollen.domain.PollenReservationStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Deterministic in-memory stand-in for the external Tree, shared across all plans in one instance.
 * Owns simulated capacity, reservation decisions and consumption; never writes application storage.
 */
public class FakePollenTreeClient implements PollenTreeClient {
    private record Request(UUID planId, int amount, String actorId) {}
    private record Requested(Request payload, UUID reservationId) {}
    private record ConsumptionKey(UUID planId, UUID eventId) {}
    private record Consumed(BigDecimal grams, Summary result) {}

    private final BigDecimal capacityGrams;
    private final Map<UUID, PollenReservation> reservations = new LinkedHashMap<>();
    private final Map<UUID, UUID> latestByPlan = new HashMap<>();
    private final Map<UUID, Requested> requests = new HashMap<>();
    private record Amended(PollenAmendmentClient.Request request, PollenAmendmentClient.Receipt receipt) {}
    private final Map<UUID, Amended> amendments = new HashMap<>();
    private final Set<UUID> retiredPending = new HashSet<>();
    private static final String AMENDMENT_VERSION = com.seasonplan.pollen.application.EducationalPollenAmendmentPolicy.CAPABILITY_VERSION;
    private final Map<ConsumptionKey, Consumed> consumption = new HashMap<>();
    private final Map<UUID, BigDecimal> actualByReservation = new HashMap<>();
    private long capacityVersion;
    private long consumptionVersion;

    public FakePollenTreeClient(BigDecimal capacityGrams) {
        Objects.requireNonNull(capacityGrams);
        if (capacityGrams.signum() < 0) throw new IllegalArgumentException("capacity must not be negative");
        this.capacityGrams = capacityGrams;
    }

    @Override public Optional<PollenAmendmentClient> amendmentClient() {
        return Optional.of(new PollenAmendmentClient() {
            @Override public Capabilities capabilities() { return new Capabilities(AMENDMENT_VERSION, Set.of(AmendmentMode.ATOMIC_PENDING_REPLACEMENT)); }
            @Override public Receipt amend(PollenAmendmentClient.Request request) { return amendConfirmed(request); }
            @Override public Optional<Receipt> lookup(UUID id) { synchronized (FakePollenTreeClient.this) {
                return Optional.ofNullable(amendments.get(id)).map(Amended::receipt);
            } }
        });
    }

    private synchronized PollenAmendmentClient.Receipt amendConfirmed(PollenAmendmentClient.Request request) {
        var prior = amendments.get(request.providerOperationId());
        if (prior != null) {
            if (!prior.request().equals(request)) throw invalid("operationId", "retry payload must not change");
            return prior.receipt();
        }
        var original = requiredReservation(request.originalReservationId());
        if (request.mode() != AmendmentMode.ATOMIC_PENDING_REPLACEMENT || !AMENDMENT_VERSION.equals(request.capabilitiesVersion())
                || !original.seasonPlanId().equals(request.planId()) || original.status() != PollenReservationStatus.CONFIRMED
                || original.requestedAmount() != request.previousGrams() || original.requestedAmount() == request.requestedGrams()
                || !Objects.equals(latestByPlan.get(request.planId()), original.id())
                || findAuthoritativeConfirmedBySeasonPlanId(request.planId()).map(r -> !r.id().equals(original.id())).orElse(true))
            throw invalid("reservation", "current confirmed reservation required");
        requireCapacity(request.planId(), request.requestedGrams(), "requestedAmount");
        UUID id = UUID.nameUUIDFromBytes(("pollen-amendment:" + request.providerOperationId()).getBytes(StandardCharsets.UTF_8));
        var replacement = new PollenReservation(id, request.planId(), request.requestedGrams());
        reservations.values().stream().filter(r -> r.seasonPlanId().equals(request.planId()) && r.status() == PollenReservationStatus.PENDING)
                .map(PollenReservation::id).forEach(retiredPending::add);
        reservations.put(id, replacement);
        latestByPlan.put(request.planId(), id);
        var receipt = new PollenAmendmentClient.Receipt(request.providerOperationId(), original.id(), request.mode(), AMENDMENT_VERSION, ReservationReceipt.copyOf(replacement));
        amendments.put(request.providerOperationId(), new Amended(request, receipt));
        return receipt;
    }

    @Override
    public synchronized PollenCapacity capacity() {
        Map<UUID, PollenReservation> confirmedByPlan = new HashMap<>();
        reservations.values().stream().filter(r -> r.status() == PollenReservationStatus.CONFIRMED)
                .forEach(r -> confirmedByPlan.put(r.seasonPlanId(), r));
        return new PollenCapacity(com.seasonplan.pollen.domain.PollenCapacityPolicy.available(capacityGrams, confirmedByPlan.values()), "capacity-" + capacityVersion);
    }

    @Override
    public synchronized Optional<PollenReservation> findById(UUID reservationId) {
        return Optional.ofNullable(reservations.get(reservationId)).map(this::snapshot);
    }

    @Override
    public synchronized Optional<PollenReservation> findLatestBySeasonPlanId(UUID seasonPlanId) {
        return findById(latestByPlan.get(seasonPlanId));
    }

    @Override
    public synchronized Optional<PollenReservation> findAuthoritativeConfirmedBySeasonPlanId(UUID seasonPlanId) {
        return reservations.values().stream()
                .filter(reservation -> reservation.seasonPlanId().equals(seasonPlanId)
                        && reservation.status() == PollenReservationStatus.CONFIRMED)
                .reduce((older, newer) -> newer).map(this::snapshot);
    }

    @Override
    public synchronized Optional<PollenReservation> lookupRequest(UUID providerRequestId) {
        Requested requested = requests.get(providerRequestId);
        return requested == null ? Optional.empty() : findById(requested.reservationId());
    }

    @Override
    public synchronized PollenReservation requestReservation(UUID seasonPlanId, UUID requestId, int requestedAmount, String actorId) {
        Objects.requireNonNull(seasonPlanId);
        Objects.requireNonNull(requestId);
        Request payload = new Request(seasonPlanId, requestedAmount, actorId);
        Requested existing = requests.get(requestId);
        if (existing != null) {
            if (!existing.payload().equals(payload)) throw invalid("requestId", "retry payload must not change");
            return snapshot(reservations.get(existing.reservationId()));
        }
        requireCapacity(seasonPlanId, requestedAmount, "requestedAmount");
        UUID id = UUID.nameUUIDFromBytes(("pollen-reservation:" + seasonPlanId + ":" + requestId).getBytes(StandardCharsets.UTF_8));
        PollenReservation reservation = new PollenReservation(id, seasonPlanId, requestedAmount);
        reservations.put(id, reservation);
        requests.put(requestId, new Requested(payload, id));
        latestByPlan.put(seasonPlanId, id);
        return snapshot(reservation);
    }

    @Override
    public synchronized PollenReservation confirmReservation(UUID reservationId, int confirmedAmount, String comment, String actorId) {
        PollenReservation reservation = requiredReservation(reservationId);
        if (retiredPending.contains(reservationId)) throw invalid("reservation", "pending reservation was superseded");
        boolean pending = decisionAllowed(reservation, PollenReservationStatus.CONFIRMED, confirmedAmount, comment, actorId);
        if (pending) requireCapacity(reservation.seasonPlanId(), confirmedAmount, "confirmedAmount");
        reservation.confirm(confirmedAmount, comment, actorId);
        if (pending) capacityVersion++;
        return snapshot(reservation);
    }

    @Override
    public synchronized PollenReservation rejectReservation(UUID reservationId, String comment, String actorId) {
        PollenReservation reservation = requiredReservation(reservationId);
        decisionAllowed(reservation, PollenReservationStatus.REJECTED, null, comment, actorId);
        reservation.reject(comment, actorId);
        return snapshot(reservation);
    }

    @Override
    public synchronized Optional<Summary> summary(UUID planId) {
        return findLatestBySeasonPlanId(planId)
                .filter(reservation -> reservation.status() == PollenReservationStatus.CONFIRMED)
                .map(reservation -> new Summary(reservation.id(), BigDecimal.valueOf(reservation.confirmedAmount()),
                        actualByReservation.getOrDefault(reservation.id(), BigDecimal.ZERO), "consumption-" + consumptionVersion));
    }

    @Override public synchronized EventLookup lookupConsumption(UUID planId, UUID eventId) {
        var event = consumption.get(new ConsumptionKey(planId, eventId));
        if (event == null) return new EventLookup(EventLookupStatus.ABSENT, null);
        var result = event.result();
        return new EventLookup(EventLookupStatus.ACCEPTED, new com.seasonplan.pollen.domain.ConsumptionIntent.Receipt(
                planId, eventId, event.grams(), result.reservationId(), result.confirmedGrams(), result.actualGrams(), result.version()));
    }

    @Override
    public synchronized Summary recordConsumption(UUID planId, UUID clientEventId, BigDecimal grams) {
        Objects.requireNonNull(planId);
        Objects.requireNonNull(clientEventId);
        Objects.requireNonNull(grams);
        BigDecimal normalized = com.seasonplan.pollen.domain.PollenConsumptionPolicy.normalize(grams);
        ConsumptionKey key = new ConsumptionKey(planId, clientEventId);
        Consumed existing = consumption.get(key);
        if (existing != null) {
            if (existing.grams().compareTo(normalized) != 0) throw invalid("clientEventId", "retry payload must not change");
            return existing.result();
        }
        Summary current = summary(planId).orElseThrow(() -> invalid("pollenReservation", "confirmed pollen reservation is required"));
        BigDecimal actual = current.actualGrams().add(normalized);
        consumptionVersion++;
        Summary result = new Summary(current.reservationId(), current.confirmedGrams(), actual, "consumption-" + consumptionVersion);
        actualByReservation.put(current.reservationId(), actual);
        consumption.put(key, new Consumed(normalized, result));
        return result;
    }

    private void requireCapacity(UUID planId, int amount, String field) {
        com.seasonplan.pollen.domain.PollenConsumptionPolicy.requirePositive(amount, field);
        BigDecimal existing = findAuthoritativeConfirmedBySeasonPlanId(planId)
                .map(r -> BigDecimal.valueOf(r.confirmedAmount())).orElse(BigDecimal.ZERO);
        try { com.seasonplan.pollen.domain.PollenCapacityPolicy.requireAvailable(amount, field, capacity().availableGrams().add(existing)); }
        catch (DomainValidationException denial) { throw com.seasonplan.pollen.application.port.PollenProviderRejectedException.insufficientCapacity(field); }
    }

    private boolean decisionAllowed(PollenReservation value, PollenReservationStatus target, Integer amount, String comment, String actor) {
        try { return value.requiresDecision(target, amount, comment, actor); }
        catch (com.seasonplan.shared.domain.DomainValidationException denial) { throw new com.seasonplan.pollen.application.port.PollenProviderRejectedException(denial.fieldErrors()); }
    }

    private PollenReservation requiredReservation(UUID id) {
        PollenReservation reservation = reservations.get(id);
        if (reservation == null) throw new NotFoundException("pollen reservation not found: " + id);
        return reservation;
    }

    private PollenReservation snapshot(PollenReservation reservation) {
        PollenReservation copy = new PollenReservation(reservation.id(), reservation.seasonPlanId(), reservation.requestedAmount());
        if (reservation.status() == PollenReservationStatus.CONFIRMED) {
            copy.confirm(reservation.confirmedAmount(), reservation.comment(), reservation.confirmedBy());
        } else if (reservation.status() == PollenReservationStatus.REJECTED) {
            copy.reject(reservation.comment(), reservation.confirmedBy());
        }
        return copy;
    }

    private DomainValidationException invalid(String field, String message) {
        return new com.seasonplan.pollen.application.port.PollenProviderRejectedException(Map.of(field, List.of(message)));
    }
}
