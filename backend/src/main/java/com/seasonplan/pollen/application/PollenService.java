package com.seasonplan.pollen.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.pollen.api.PollenCommandPendingException;
import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.api.PollenResources.Amended;
import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.pollen.api.PollenResources.Clearance;
import com.seasonplan.pollen.api.PollenResources.Operation;
import com.seasonplan.pollen.api.PollenResources.OperationKind;
import com.seasonplan.pollen.api.PollenResources.OperationState;
import com.seasonplan.pollen.api.PollenTreeUnavailableException;
import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.pollen.application.port.PollenAmendmentClient;
import com.seasonplan.pollen.application.port.PollenAmendmentPolicy;
import com.seasonplan.pollen.application.port.PollenConsumptionWarningPolicy;
import com.seasonplan.pollen.application.port.PollenIntentRepository;
import com.seasonplan.pollen.application.port.PollenProviderRejectedException;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.application.port.RemoteCommandBoundary;
import com.seasonplan.pollen.domain.ConsumptionIntent;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenConsumptionPolicy;
import com.seasonplan.pollen.domain.PollenIntent;
import com.seasonplan.pollen.domain.PollenIntent.Amendment;
import com.seasonplan.pollen.domain.PollenIntent.Kind;
import com.seasonplan.pollen.domain.PollenIntent.Payload;
import com.seasonplan.pollen.domain.PollenIntent.State;
import com.seasonplan.pollen.domain.PollenIntent.Step;
import com.seasonplan.pollen.domain.PollenIntentPolicy;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.pollen.domain.ReservationBinding;
import com.seasonplan.pollen.domain.ReservationReceipt;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.EmergencyRestrictions;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Pollen owner. Durable reservation phases never hold a DB transaction across provider mutation.
 */
public class PollenService {
  private final SeasonQueries seasons;
  private final PollenTreeClient client;
  private final Supplier<NotificationOutbox> outbox;
  private final CommandTransaction transactions;
  private final AuditTrail audit;
  private final Clock clock;
  private final PollenIntentRepository intents;
  private final RemoteCommandBoundary boundary;
  private final PollenConsumptionWarningPolicy warningPolicy;
  private final EmergencyRestrictions restrictions;
  private final com.seasonplan.season.api.ReservationRejection rejections;
  private static final String CAPACITY_DEFICIT_PREFIX = "capacity:";

  /** Creates a pollen service with its required collaborators. */
  public PollenService(
      SeasonQueries seasons,
      PollenTreeClient client,
      Supplier<NotificationOutbox> outbox,
      CommandTransaction transactions,
      AuditTrail audit,
      Clock clock,
      PollenIntentRepository intents,
      RemoteCommandBoundary boundary,
      PollenConsumptionWarningPolicy warningPolicy,
      EmergencyRestrictions restrictions,
      com.seasonplan.season.api.ReservationRejection rejections) {
    this.rejections = Objects.requireNonNull(rejections);
    this.seasons = seasons;
    this.client = client;
    this.outbox = outbox;
    this.transactions = transactions;
    this.audit = audit;
    this.clock = clock;
    this.intents = Objects.requireNonNull(intents);
    this.boundary = Objects.requireNonNull(boundary);
    this.warningPolicy = Objects.requireNonNull(warningPolicy);
    this.restrictions = Objects.requireNonNull(restrictions);
  }

  /** Requests pollen for the current plan revision, using a stable request ID when supplied. */
  public PollenReservation requestReservation(
      UUID planId, int amount, ActorRole role, String actorId) {
    return requestReservation(planId, BigDecimal.valueOf(amount), role, actorId);
  }

  /** Exact grams retain the historical no-key replay identity. */
  public PollenReservation requestReservation(
      UUID planId, BigDecimal amount, ActorRole role, String actorId) {
    return requestReservation(planId, null, amount, role, actorId);
  }

  /** Requests pollen for the current plan revision, using a stable request ID when supplied. */
  public PollenReservation requestReservation(
      UUID planId, UUID requestId, int amount, ActorRole role, String actorId) {
    return requestReservation(planId, requestId, BigDecimal.valueOf(amount), role, actorId);
  }

  /** Captures exact grams before provider dispatch and durable replay. */
  public PollenReservation requestReservation(
      UUID planId, UUID requestId, BigDecimal amount, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.REQUEST_POLLEN);
    amount = PollenConsumptionPolicy.reservationGrams(amount, "requestedAmount");
    boundary.requireOutsideTransaction();
    return execute(prepare(Kind.REQUEST, planId, requestId, null, amount, null, role, actorId));
  }

  /** Confirms the reservation. */
  public PollenReservation confirmReservation(
      UUID id, int amount, String comment, ActorRole role, String actorId) {
    return confirmReservation(id, BigDecimal.valueOf(amount), comment, role, actorId);
  }

  /** Confirms exact grams without changing a recorded terminal decision. */
  public PollenReservation confirmReservation(
      UUID id, BigDecimal amount, String comment, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.CONFIRM_POLLEN);
    amount = PollenConsumptionPolicy.reservationGrams(amount, "confirmedAmount");
    boundary.requireOutsideTransaction();
    return decision(Kind.CONFIRM, id, amount, comment, role, actorId);
  }

  /** Rejects the reservation. */
  public PollenReservation rejectReservation(
      UUID id, String comment, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.REJECT_POLLEN);
    boundary.requireOutsideTransaction();
    return decision(Kind.REJECT, id, null, comment, role, actorId);
  }

  /** Resolves the recorded outcome of a pollen reservation command. */
  public PollenReservation reconcileOperation(UUID operationId, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.REQUEST_POLLEN);
    boundary.requireOutsideTransaction();
    var intent =
        intents
            .find(operationId)
            .orElseThrow(() -> new NotFoundException("pollen operation not found"));
    return execute(new PollenIntentRepository.Claim(false, intent));
  }

  private PollenReservation decision(
      Kind kind, UUID id, BigDecimal amount, String comment, ActorRole role, String actorId) {
    ReservationBinding binding =
        intents
            .binding(id)
            .orElseGet(
                () -> {
                  get(id); // Preserve missing-resource semantics. A GET must never invent a
                  // revision binding.
                  throw new DomainValidationException(
                      Map.of(
                          "pollenReservation",
                          List.of(
                              "legacy or unbound reservation; request resources for the "
                                  + "current revision")));
                });
    return execute(prepare(kind, binding.planId(), id, id, amount, comment, role, actorId));
  }

  private PollenIntentRepository.Claim prepare(
      Kind kind,
      UUID planId,
      UUID suppliedKey,
      UUID reservationId,
      BigDecimal amount,
      String comment,
      ActorRole role,
      String actorId) {
    return transactions.execute(
        planId,
        () -> {
          var plan = seasons.get(planId);
          UUID key =
              suppliedKey != null
                  ? suppliedKey
                  : eventId(
                      "legacy-request:"
                          + planId
                          + ":"
                          + plan.materialRevision()
                          + ":"
                          + amount
                          + ":"
                          + actorId);
          UUID operationId = eventId("pollen-operation:" + kind + ":" + key);
          var existing = intents.find(operationId);
          var payload =
              new Payload(
                  kind,
                  planId,
                  plan.materialRevision(),
                  key,
                  kind == Kind.REQUEST ? UUID.randomUUID() : null,
                  reservationId,
                  amount,
                  comment,
                  actorId);
          if (existing.isPresent()) {
            existing.get().payload().requireSameInput(payload);
            return new PollenIntentRepository.Claim(false, existing.get());
          }
          PollenIntentPolicy.requireMutable(plan.status());
          if (kind != Kind.REQUEST) {
            PollenIntentPolicy.requireBinding(
                intents.binding(reservationId).orElseThrow(), plan.materialRevision());
          }
          requireSettled(planId);
          if (reservationId != null && intents.superseded(reservationId)) {
            invalidAmendment("reservation was superseded");
          }
          restrict(plan, kind, reservationId, role, actorId);
          var intent =
              new PollenIntent(
                  operationId,
                  payload,
                  State.DISPATCHED,
                  null,
                  null,
                  clock.instant().truncatedTo(ChronoUnit.MICROS));
          var claim = intents.insert(intent);
          claim.value().payload().requireSameInput(payload);
          return claim;
        });
  }

  Amended amend(Amend command, PollenAmendmentPolicy policy, CurrentActor actor) {
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.REQUEST_POLLEN);
    var actorId = actor.userId().toString();
    boundary.requireOutsideTransaction();
    var claim =
        transactions.execute(
            command.planId(),
            () -> {
              var plan = seasons.get(command.planId());
              var operationId = eventId("pollen-operation:AMEND:" + command.operationId());
              var prior = intents.find(operationId);
              if (prior.isPresent()) {
                var p = prior.get().payload();
                p.requireSameInput(
                    new Payload(
                        Kind.AMEND,
                        command.planId(),
                        plan.materialRevision(),
                        command.operationId(),
                        p.providerKey(),
                        command.reservationId(),
                        command.requestedAmount(),
                        command.reason(),
                        actorId,
                        p.amendment()));
                return new PollenIntentRepository.Claim(false, prior.get());
              }
              PollenIntentPolicy.requireMutable(plan.status());
              requireSettled(plan.id());
              var binding =
                  intents
                      .binding(command.reservationId())
                      .filter(b -> b.planId().equals(plan.id()))
                      .orElseThrow(
                          () -> new NotFoundException("bound pollen reservation not found"));
              PollenIntentPolicy.requireBinding(binding, plan.materialRevision());
              if (intents.superseded(command.reservationId())) {
                invalidAmendment("reservation was superseded");
              }
              var provider =
                  client
                      .amendmentClient()
                      .orElseThrow(
                          () ->
                              new PollenPolicyUnavailableException(
                                  "pollen-amendment-capability-v1"));
              var capabilities = provider.capabilities();
              if (capabilities == null || capabilities.modes().isEmpty()) {
                throw new PollenPolicyUnavailableException("pollen-amendment-capability-v1");
              }
              var agreement = get(command.reservationId());
              if (!plan.id().equals(agreement.seasonPlanId())
                  || !command.reservationId().equals(agreement.id())
                  || agreement.status() != PollenReservationStatus.PENDING
                      && agreement.status() != PollenReservationStatus.CONFIRMED
                  || agreement.requestedAmount().equals(command.requestedAmount())) {
                invalidAmendment(
                    "only a changed volume for a pending or confirmed agreement can be amended");
              }
              if (agreement.status() == PollenReservationStatus.CONFIRMED
                  && (client
                          .findLatestBySeasonPlanId(plan.id())
                          .map(r -> !r.id().equals(agreement.id()))
                          .orElse(true)
                      || client
                          .findAuthoritativeConfirmedBySeasonPlanId(plan.id())
                          .map(r -> !r.id().equals(agreement.id()))
                          .orElse(true))) {
                invalidAmendment("only the current confirmed agreement can be amended");
              }
              var decision =
                  policy.decide(command, plan, facts(agreement), capabilities.modes(), actor);
              if (decision == null) {
                throw new PollenPolicyUnavailableException("pollen-amendment-policy-v1");
              }
              if (!decision.allowed()) {
                throw new AccessDeniedForRoleException("Pollen amendment not permitted");
              }
              if (!capabilities.modes().contains(decision.mode())) {
                throw new PollenPolicyUnavailableException("pollen-amendment-capability-v1");
              }
              if (agreement.status() == PollenReservationStatus.CONFIRMED
                  && (decision.mode() != AmendmentMode.ATOMIC_PENDING_REPLACEMENT
                      || !EducationalPollenAmendmentPolicy.POLICY_VERSION.equals(
                          decision.policyVersion())
                      || !EducationalPollenAmendmentPolicy.CAPABILITY_VERSION.equals(
                          capabilities.version()))) {
                throw new PollenPolicyUnavailableException(
                    "confirmed-pollen-amendment-educational-v1");
              }
              restrict(plan, Kind.AMEND, agreement.id(), role, actorId);
              var payload =
                  new Payload(
                      Kind.AMEND,
                      plan.id(),
                      plan.materialRevision(),
                      command.operationId(),
                      UUID.randomUUID(),
                      agreement.id(),
                      command.requestedAmount(),
                      command.reason(),
                      actorId,
                      new Amendment(
                          decision.mode(),
                          agreement.requestedAmount(),
                          decision.policyVersion(),
                          capabilities.version()));
              var result =
                  intents.insert(
                      new PollenIntent(
                          operationId,
                          payload,
                          State.DISPATCHED,
                          null,
                          null,
                          clock.instant().truncatedTo(ChronoUnit.MICROS)));
              result.value().payload().requireSameInput(payload);
              return result;
            });
    var amended = execute(claim);
    return new Amended(operation(command.planId(), claim.value().id()), facts(amended));
  }

  private static void invalidAmendment(String reason) {
    throw new DomainValidationException(Map.of("reservation", List.of(reason)));
  }

  private void restrict(
      SeasonFacts plan, Kind kind, UUID reservationId, ActorRole role, String actorId) {
    var operation =
        switch (kind) {
          case REQUEST -> EmergencyRestrictions.Operation.POLLEN_REQUEST;
          case CONFIRM -> EmergencyRestrictions.Operation.POLLEN_CONFIRM;
          case REJECT -> EmergencyRestrictions.Operation.POLLEN_REJECT;
          case AMEND -> EmergencyRestrictions.Operation.POLLEN_AMEND;
        };
    restrictions.requireAllowed(
        plan,
        new EmergencyRestrictions.Attempt(operation, reservationId, null),
        Set.of(role),
        actorId);
  }

  private PollenReservation dispatchAmendment(Payload p) {
    var provider = client.amendmentClient().orElseThrow();
    return validatedAmendment(
        p,
        provider.amend(
            new PollenAmendmentClient.Request(
                p.providerKey(),
                p.planId(),
                p.reservationId(),
                p.amendment().previousGrams(),
                p.amount(),
                p.comment(),
                p.actorId(),
                p.amendment().mode(),
                p.amendment().capabilityVersion())));
  }

  private PollenReservation validatedAmendment(Payload p, PollenAmendmentClient.Receipt receipt) {
    if (receipt == null
        || !p.providerKey().equals(receipt.providerOperationId())
        || !p.reservationId().equals(receipt.originalReservationId())
        || p.amendment().mode() != receipt.mode()
        || !p.amendment().capabilityVersion().equals(receipt.capabilitiesVersion())) {
      invalidAmendment("provider amendment receipt does not match the operation");
    }
    return receipt.agreement().snapshot();
  }

  private PollenReservation execute(PollenIntentRepository.Claim claim) {
    PollenIntent intent = claim.value();
    if (claim.inserted()) {
      try {
        Payload p = intent.payload();
        PollenReservation result =
            switch (p.kind()) {
              case REQUEST ->
                  client.requestReservation(p.planId(), p.providerKey(), p.amount(), p.actorId());
              case CONFIRM ->
                  client.confirmReservation(
                      p.reservationId(), p.amount(), p.comment(), p.actorId());
              case REJECT -> client.rejectReservation(p.reservationId(), p.comment(), p.actorId());
              case AMEND -> dispatchAmendment(p);
            };
        intent = remember(intent, ReservationReceipt.copyOf(result));
      } catch (PollenProviderRejectedException denial) {
        String field =
            denial.fieldErrors().keySet().stream().findFirst().orElse("pollenReservation");
        PollenIntent rejected =
            intent.denied(denial.capacityDeficit() ? CAPACITY_DEFICIT_PREFIX + field : field);
        transactions.execute(
            intent.payload().planId(),
            () -> {
              intents.update(rejected);
              return null;
            });
        if (denial.capacityDeficit()) {
          notifyCapacityDeficit(rejected);
        }
        throw denial;

      } catch (RuntimeException uncertain) {
        markUnknown(intent);
        throw new PollenCommandPendingException(intent.id());
      }
    }
    // RECEIVED is committed before local audit/application. Audit failure cannot erase its receipt.
    for (; ; ) {
      switch (intent.nextStep()) {
        case RECONCILE -> {
          Optional<PollenReservation> observed;
          try {
            observed = reconcile(intent);
          } catch (RuntimeException failure) {
            markUnknown(intent);
            throw new PollenCommandPendingException(intent.id());
          }
          if (observed.isEmpty()) {
            markUnknown(intent);
            throw new PollenCommandPendingException(intent.id());
          }
          try {
            intent = remember(intent, ReservationReceipt.copyOf(observed.get()));
          } catch (RuntimeException failure) {
            markUnknown(intent);
            throw new PollenCommandPendingException(intent.id());
          }
        }
        case APPLY -> intent = apply(intent);
        case RETURN -> {
          PollenIntentPolicy.requireRevision(
              intent.payload().materialRevision(),
              seasons.get(intent.payload().planId()).materialRevision());
          return intent.receipt().snapshot();
        }
        case OBSOLETE -> PollenIntentPolicy.obsolete();
        case DENIED -> {
          if (intent.denialField().startsWith(CAPACITY_DEFICIT_PREFIX)) {
            notifyCapacityDeficit(intent);
            throw PollenProviderRejectedException.insufficientCapacity(
                intent.denialField().substring(CAPACITY_DEFICIT_PREFIX.length()));
          }
          if ("notFound".equals(intent.denialField())) {
            throw new NotFoundException("Pollen Tree resource not found");
          }
          throw new PollenProviderRejectedException(
              Map.of(intent.denialField(), List.of("Pollen Tree rejected the operation")));
        }
        default -> {}
      }
    }
  }

  private void notifyCapacityDeficit(PollenIntent denied) {
    // The provider denial commits first. If local notification fails, replay must not redispatch
    // the provider operation.
    var payload = denied.payload();
    transactions.execute(
        payload.planId(),
        () -> {
          var plan = seasons.get(payload.planId());
          String key = "pollen-capacity-deficit:" + denied.id();
          String subject =
              payload.reservationId() == null
                  ? denied.id().toString()
                  : payload.reservationId().toString();
          var entry =
              audit.appendOnceForObject(
                  eventId(key),
                  plan.id(),
                  subject,
                  AuditAction.POLLEN_CAPACITY_DEFICIT,
                  payload.actorId(),
                  "Pollen Tree denied "
                      + payload.kind()
                      + " for insufficient capacity; requested grams="
                      + payload.amount());
          var recipients = new java.util.HashSet<String>();
          recipients.add(plan.createdBy());
          recipients.add(payload.actorId());
          outbox
              .get()
              .enqueue(
                  new NotificationOutbox.Event(
                      key,
                      plan.id(),
                      entry.action().name(),
                      recipients,
                      Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
                      "Pollen Tree rejected the requested volume due to insufficient capacity",
                      entry.createdAt()));
          return null;
        });
  }

  private PollenIntent remember(PollenIntent original, ReservationReceipt receipt) {
    return transactions.execute(
        original.payload().planId(),
        () -> {
          var recorded = intents.find(original.id()).orElseThrow().received(receipt);
          intents.update(recorded);
          return recorded;
        });
  }

  private void markUnknown(PollenIntent original) {
    transactions.execute(
        original.payload().planId(),
        () -> {
          var current = intents.find(original.id()).orElseThrow();
          intents.update(current.uncertain());
          return null;
        });
  }

  private Optional<PollenReservation> reconcile(PollenIntent intent) {
    Payload p = intent.payload();
    if (p.kind() == Kind.REQUEST) {
      return client.lookupRequest(p.providerKey());
    }
    if (p.kind() == Kind.AMEND) {
      return client
          .amendmentClient()
          .flatMap(provider -> provider.lookup(p.providerKey()))
          .map(receipt -> validatedAmendment(p, receipt));
    }
    return client
        .findById(p.reservationId())
        .filter(
            value ->
                value.seasonPlanId().equals(p.planId())
                    && Objects.equals(value.comment(), p.comment())
                    && Objects.equals(value.confirmedBy(), p.actorId())
                    && (p.kind() == Kind.CONFIRM
                            && value.status() == PollenReservationStatus.CONFIRMED
                            && Objects.equals(value.confirmedAmount(), p.amount())
                        || p.kind() == Kind.REJECT
                            && value.status() == PollenReservationStatus.REJECTED));
  }

  private PollenIntent apply(PollenIntent original) {
    return transactions.execute(
        original.payload().planId(),
        () -> {
          var current = intents.find(original.id()).orElseThrow();
          if (current.nextStep() != Step.APPLY) {
            return current;
          }
          var plan = seasons.get(current.payload().planId());
          var applied =
              current.applied(plan.materialRevision(), PollenIntentPolicy.terminal(plan.status()));
          if (current.payload().kind() == Kind.REQUEST
              || current.payload().kind() == Kind.AMEND
                  && current.payload().amendment().mode()
                      == AmendmentMode.ATOMIC_PENDING_REPLACEMENT) {
            intents.bind(
                new ReservationBinding(
                    current.receipt().id(),
                    current.payload().planId(),
                    current.payload().materialRevision(),
                    current.id()));
          }
          current
              .auditAction()
              .ifPresent(
                  action ->
                      audit.appendOnce(
                          eventId("pollen-audit:" + current.id()),
                          plan.id(),
                          action,
                          current.payload().actorId(),
                          "reservationId="
                              + current.receipt().id()
                              + "; materialRevision="
                              + current.payload().materialRevision()
                              + "; "
                              + Objects.toString(current.payload().comment(), "")
                              + (current.payload().amendment() == null
                                  ? ""
                                  : "; policy="
                                      + current.payload().amendment().policyVersion()
                                      + "; capability="
                                      + current.payload().amendment().capabilityVersion())));
          intents.update(applied);
          if (applied.state() == State.APPLIED && current.matchesExplicitRejection()) {
            intents
                .latestBinding(plan.id(), plan.materialRevision())
                .filter(
                    binding ->
                        binding.reservationId().equals(current.receipt().id())
                            && !intents.superseded(binding.reservationId())
                            && !intents.hasOtherPossibleFunding(
                                plan.id(), plan.materialRevision(), binding.reservationId()))
                .flatMap(binding -> intents.find(binding.requestOperationId()))
                .ifPresent(
                    request ->
                        rejections.returnForRejection(
                            new com.seasonplan.season.api.ReservationRejection.Evidence(
                                plan.id(),
                                plan.materialRevision(),
                                current.receipt().id(),
                                current.id(),
                                request.createdAt(),
                                current.createdAt(),
                                current.payload().actorId(),
                                current.receipt().comment())));
          }
          return applied;
        });
  }

  /**
   * Immutable binding metadata only; never derive a binding from current season state or a provider
   * GET.
   */
  public Long bindingRevision(UUID reservationId, UUID planId) {
    return intents
        .binding(reservationId)
        .filter(binding -> binding.planId().equals(planId))
        .map(ReservationBinding::materialRevision)
        .orElse(null);
  }

  Optional<UUID> unresolvedId(UUID planId) {
    return intents.unresolvedOperation(planId).or(() -> intents.unresolvedConsumption(planId));
  }

  /** Reports whether the plan has an unresolved pollen command. */
  public boolean unresolved(UUID planId) {
    return unresolvedId(planId).isPresent();
  }

  ReservationFacts facts(PollenReservation value) {
    return new ReservationFacts(
        value.id(),
        value.seasonPlanId(),
        value.requestedAmount(),
        value.confirmedAmount(),
        value.status(),
        value.comment(),
        value.confirmedBy(),
        bindingRevision(value.id(), value.seasonPlanId()),
        unresolved(value.seasonPlanId()));
  }

  Optional<Clearance> cancellationClearance(UUID planId) {
    requireSettled(planId);
    return client
        .cancellationClearance(planId)
        .map(
            value -> {
              if (!planId.equals(value.planId())) {
                throw new PollenTreeUnavailableException(
                    "Cancellation clearance identity mismatch");
              }
              return new Clearance(value.providerVersion(), value.receiptId(), value.clear());
            });
  }

  Optional<Boolean> draftDeletionClearance(UUID planId) {
    var result = client.draftDeletionClearance(planId);
    if (result == null || result.filter(value -> !planId.equals(value.planId())).isPresent()) {
      throw new PollenTreeUnavailableException("Draft deletion clearance identity mismatch");
    }
    return result.map(PollenTreeClient.CancellationClearance::clear);
  }

  Operation operation(UUID planId, UUID id) {
    return intents
        .find(id)
        .filter(i -> i.payload().planId().equals(planId))
        .map(
            i -> {
              var p = i.payload();
              var a = p.amendment();
              return new Operation(
                  id,
                  planId,
                  p.materialRevision(),
                  OperationKind.valueOf(p.kind().name()),
                  OperationState.valueOf(i.state().name()),
                  i.createdAt(),
                  i.receipt() == null ? p.reservationId() : i.receipt().id(),
                  a == null ? null : a.policyVersion(),
                  a == null ? null : a.capabilityVersion());
            })
        .or(
            () ->
                intents
                    .findConsumption(id)
                    .filter(i -> i.planId().equals(planId))
                    .map(
                        i ->
                            new Operation(
                                id,
                                planId,
                                i.materialRevision(),
                                OperationKind.CONSUME,
                                OperationState.valueOf(i.state().name()),
                                i.createdAt(),
                                i.receipt() == null
                                    ? i.expectedReservationId()
                                    : i.receipt().reservationId(),
                                i.warningPolicyVersion(),
                                null)))
        .orElseThrow(() -> new NotFoundException("pollen operation not found"));
  }

  /** Returns the pollen reservation by ID. */
  public PollenReservation get(UUID id) {
    return client
        .findById(id)
        .orElseThrow(() -> new NotFoundException("pollen reservation not found: " + id));
  }

  /** Returns the latest reservation for the season plan, if one exists. */
  public Optional<PollenReservation> findLatestBySeasonPlanId(UUID id) {
    return client.findLatestBySeasonPlanId(id);
  }

  /** Looks up the provider-confirmed reservation for the season plan. */
  public Optional<PollenReservation> findAuthoritativeConfirmedBySeasonPlanId(UUID id) {
    return client.findAuthoritativeConfirmedBySeasonPlanId(id);
  }

  /** Returns the usage. */
  public Optional<PollenUsage> usage(UUID id) {
    requireSettled(id);
    return client.summary(id).map(PollenTreeClient.Summary::snapshot);
  }

  /** Returns the capacity for pollen. */
  public PollenCapacity capacity() {
    return client.capacity();
  }

  /** Resolves recorded consumption without dispatching it twice. */
  public PollenUsage reconcileConsumption(UUID operationId, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.RECORD_POLLEN_CONSUMPTION);
    boundary.requireOutsideTransaction();
    var notifications = Objects.requireNonNull(outbox.get(), "consumption outbox is required");
    return completeConsumption(
        intents
            .findConsumption(operationId)
            .orElseThrow(() -> new NotFoundException("consumption operation not found")),
        notifications);
  }

  /** Records pollen consumption with a stable event ID to prevent duplicate usage. */
  public PollenUsage recordConsumption(
      UUID planId, UUID clientEventId, BigDecimal grams, ActorRole role, String actorId) {
    LifecycleAccessPolicy.require(role, LifecyclePermission.RECORD_POLLEN_CONSUMPTION);
    Objects.requireNonNull(clientEventId);
    BigDecimal amount = PollenConsumptionPolicy.normalize(grams);
    boundary.requireOutsideTransaction();
    NotificationOutbox notifications =
        Objects.requireNonNull(outbox.get(), "consumption outbox is required");
    UUID id = eventId("pollen-consumption-operation:" + planId + ":" + clientEventId);
    var existing = intents.findConsumption(id);
    if (existing.isPresent()) {
      existing.get().requireSame(planId, amount, actorId);
      return completeConsumption(existing.get(), notifications);
    }
    var policyVersion = requireWarningVersion(warningPolicy.version());
    // Historical keys must not be reinterpreted as fresh provider nonces. Unsupported lookup fails
    // closed.
    var lookup = client.lookupConsumption(planId, clientEventId);
    var historical =
        lookup != null && lookup.status() == PollenTreeClient.EventLookupStatus.ACCEPTED
            ? lookup.receipt()
            : null;
    if (historical != null) {
      historical.requireHistoricalAmount(planId, clientEventId, amount);
    }
    var expected =
        historical != null
            ? historical.reservationId()
            : client.summary(planId).map(PollenTreeClient.Summary::reservationId).orElse(null);
    if (lookup != null && lookup.status() == PollenTreeClient.EventLookupStatus.ABSENT) {
      PollenConsumptionPolicy.requireAgreement(expected);
    }
    var claim =
        transactions.execute(
            planId,
            () -> {
              var raced = intents.findConsumption(id);
              if (raced.isPresent()) {
                raced.get().requireSame(planId, amount, actorId);
                return new PollenIntentRepository.ConsumptionClaim(false, raced.get());
              }
              var plan = seasons.get(planId);
              PollenConsumptionPolicy.requireConsumptionState(plan.status());
              requireSettled(planId);
              var intent =
                  new ConsumptionIntent(
                      id,
                      planId,
                      plan.materialRevision(),
                      clientEventId,
                      amount,
                      actorId,
                      expected,
                      ConsumptionIntent.State.DISPATCHED,
                      null,
                      clock.instant().truncatedTo(ChronoUnit.MICROS),
                      policyVersion);
              if (lookup == null
                  || lookup.status() != PollenTreeClient.EventLookupStatus.ABSENT
                      && lookup.status() != PollenTreeClient.EventLookupStatus.ACCEPTED) {
                intent = intent.uncertain();
              } else if (lookup.status() == PollenTreeClient.EventLookupStatus.ACCEPTED) {
                intent = intent.received(lookup.receipt());
              }
              return intents.insertConsumption(intent);
            });
    var intent = claim.value();
    if (claim.inserted() && intent.state() == ConsumptionIntent.State.DISPATCHED) {
      try {
        var summary = client.recordConsumption(planId, clientEventId, amount);
        intent =
            rememberConsumption(
                intent,
                new ConsumptionIntent.Receipt(
                    planId,
                    clientEventId,
                    amount,
                    summary.reservationId(),
                    summary.confirmedGrams(),
                    summary.actualGrams(),
                    summary.version()));
      } catch (PollenProviderRejectedException denial) {
        final var dispatched = intent;
        transactions.execute(
            planId,
            () -> {
              intents.updateConsumption(
                  intents.findConsumption(dispatched.id()).orElseThrow().denied());
              return null;
            });
        throw denial;
      } catch (RuntimeException uncertain) {
        unknownConsumption(intent);
        throw new PollenCommandPendingException(id);
      }
    }
    return completeConsumption(intent, notifications);
  }

  private void requireSettled(UUID planId) {
    PollenIntentPolicy.requireSettled(intents.unresolvedOperation(planId));
    PollenIntentPolicy.requireSettled(intents.unresolvedConsumption(planId));
  }

  private ConsumptionIntent rememberConsumption(
      ConsumptionIntent original, ConsumptionIntent.Receipt receipt) {
    return transactions.execute(
        original.planId(),
        () -> {
          var known = intents.findConsumption(original.id()).orElseThrow().received(receipt);
          intents.updateConsumption(known);
          return known;
        });
  }

  private void unknownConsumption(ConsumptionIntent original) {
    transactions.execute(
        original.planId(),
        () -> {
          intents.updateConsumption(
              intents.findConsumption(original.id()).orElseThrow().uncertain());
          return null;
        });
  }

  private PollenUsage completeConsumption(
      ConsumptionIntent original, NotificationOutbox notifications) {
    var intent = original;
    if (intent.state() == ConsumptionIntent.State.DENIED) {
      throw new PollenProviderRejectedException(
          Map.of("grams", List.of("Pollen Tree rejected the operation")));
    }
    if (intent.receipt() == null) {
      PollenTreeClient.EventLookup lookup;
      try {
        lookup = client.lookupConsumption(intent.planId(), intent.clientKey());
      } catch (RuntimeException uncertain) {
        unknownConsumption(intent);
        throw new PollenCommandPendingException(intent.id());
      }
      if (lookup == null || lookup.status() != PollenTreeClient.EventLookupStatus.ACCEPTED) {
        unknownConsumption(intent);
        throw new PollenCommandPendingException(intent.id());
      }
      intent = rememberConsumption(intent, lookup.receipt());
    }
    final var known = intent;
    var applied =
        transactions.execute(
            intent.planId(),
            () -> {
              var current = intents.findConsumption(known.id()).orElseThrow();
              if (current.state() != ConsumptionIntent.State.RECEIVED) {
                return current;
              }
              var plan = seasons.get(current.planId());
              var result =
                  current.apply(
                      plan.materialRevision(), PollenConsumptionPolicy.eligible(plan.status()));
              if (result.state() == ConsumptionIntent.State.APPLIED) {
                var r = current.receipt();
                var version =
                    requireWarningVersion(
                        current.warningPolicyVersion() == null
                            ? warningPolicy.versionForLegacyApplication()
                            : current.warningPolicyVersion());
                var notices = List.copyOf(warningPolicy.warnings(version, r.snapshot()));
                if (notices.stream()
                        .map(PollenConsumptionWarningPolicy.Notice::key)
                        .distinct()
                        .count()
                    != notices.size()) {
                  throw new PollenPolicyUnavailableException("pollen-consumption-warning-v1");
                }
                for (var notice : notices) {
                  notify(
                      notifications,
                      current.planId(),
                      current.clientKey(),
                      r.reservationId(),
                      notice);
                }
                audit.appendOnce(
                    eventId("pollen-consumption:" + current.planId() + ":" + current.clientKey()),
                    current.planId(),
                    AuditAction.POLLEN_CONSUMPTION_RECORDED,
                    current.actorId(),
                    current.clientKey().toString());
              }
              intents.updateConsumption(result);
              return result;
            });
    if (applied.state() != ConsumptionIntent.State.APPLIED) {
      throw new PollenCommandPendingException(applied.id());
    }
    return applied.receipt().snapshot();
  }

  private UUID eventId(String key) {
    return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
  }

  private static String requireWarningVersion(String version) {
    if (version == null || version.isBlank() || version.length() > 200) {
      throw new PollenPolicyUnavailableException("pollen-consumption-warning-v1");
    }
    return version;
  }

  private void notify(
      NotificationOutbox notifications,
      UUID planId,
      UUID eventId,
      UUID reservationId,
      PollenConsumptionWarningPolicy.Notice warning) {
    notifications.enqueue(
        new NotificationOutbox.Event(
            "pollen:" + reservationId + ":" + warning.key() + ":" + eventId,
            planId,
            "POLLEN_" + warning.key(),
            warning.recipients(),
            Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
            warning.message(),
            clock.instant()));
  }
}
