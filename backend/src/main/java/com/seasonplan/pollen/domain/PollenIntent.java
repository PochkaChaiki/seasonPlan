package com.seasonplan.pollen.domain;

import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Immutable intent and monotonic recovery state. Provider dispatch is never replayed from
 * uncertainty.
 */
public record PollenIntent(
    UUID id,
    Payload payload,
    State state,
    ReservationReceipt receipt,
    String denialField,
    Instant createdAt) {
  /** Allowed kind values for pollen intent. */
  public enum Kind {
    REQUEST,
    CONFIRM,
    REJECT,
    AMEND
  }

  /** Allowed state values for pollen intent. */
  public enum State {
    DISPATCHED,
    UNKNOWN,
    RECEIVED,
    APPLIED,
    OBSOLETE,
    DENIED
  }

  /** Supported values for step. */
  public enum Step {
    RECONCILE,
    APPLY,
    RETURN,
    OBSOLETE,
    DENIED
  }

  /** Amendment for pollen intent. */
  public record Amendment(
      AmendmentMode mode,
      BigDecimal previousGrams,
      String policyVersion,
      String capabilityVersion) {
    /** Preserves whole-gram callers while storing decimal evidence. */
    public Amendment(
        AmendmentMode mode, int previousGrams, String policyVersion, String capabilityVersion) {
      this(mode, BigDecimal.valueOf(previousGrams), policyVersion, capabilityVersion);
    }

    /** Initializes the amendment and validates its inputs. */
    public Amendment {
      previousGrams = PollenConsumptionPolicy.reservationGrams(previousGrams, "previousGrams");
      Objects.requireNonNull(mode);
      if (policyVersion == null
          || policyVersion.isBlank()
          || capabilityVersion == null
          || capabilityVersion.isBlank()) {
        invalid("amendment", "versioned amendment evidence is required");
      }
    }
  }

  /** Payload for pollen intent. */
  public record Payload(
      Kind kind,
      UUID planId,
      long materialRevision,
      UUID clientKey,
      UUID providerKey,
      UUID reservationId,
      BigDecimal amount,
      String comment,
      String actorId,
      Amendment amendment) {
    /** Initializes the payload and validates its inputs. */
    public Payload(
        Kind kind,
        UUID planId,
        long materialRevision,
        UUID clientKey,
        UUID providerKey,
        UUID reservationId,
        Number amount,
        String comment,
        String actorId) {
      this(
          kind,
          planId,
          materialRevision,
          clientKey,
          providerKey,
          reservationId,
          amount == null ? null : PollenConsumptionPolicy.reservationGrams(amount, "amount"),
          comment,
          actorId,
          null);
    }

    /** Preserves whole-gram callers while storing decimal evidence. */
    public Payload(
        Kind kind,
        UUID planId,
        long materialRevision,
        UUID clientKey,
        UUID providerKey,
        UUID reservationId,
        Number amount,
        String comment,
        String actorId,
        Amendment amendment) {
      this(
          kind,
          planId,
          materialRevision,
          clientKey,
          providerKey,
          reservationId,
          amount == null ? null : PollenConsumptionPolicy.reservationGrams(amount, "amount"),
          comment,
          actorId,
          amendment);
    }

    /** Initializes the payload and validates its inputs. */
    public Payload {
      if (amount != null) {
        amount = PollenConsumptionPolicy.reservationGrams(amount, "amount");
      }
      Objects.requireNonNull(kind);
      Objects.requireNonNull(planId);
      Objects.requireNonNull(clientKey);
      if (materialRevision < 0) {
        invalid("materialRevision", "material revision is required");
      }
      if (actorId == null || actorId.isBlank()) {
        invalid("actorId", "operation actor is required");
      }
      if (kind == Kind.REQUEST || kind == Kind.AMEND) {
        Objects.requireNonNull(providerKey);
      }
      if (kind != Kind.REQUEST) {
        Objects.requireNonNull(reservationId);
      }
      if ((kind == Kind.AMEND) != (amendment != null)) {
        invalid("amendment", "amendment evidence mismatch");
      }
      if (amendment != null
          && (Objects.equals(amount, amendment.previousGrams())
              || comment == null
              || comment.isBlank())) {
        invalid("requestedAmount", "changed amount and amendment reason are required");
      }
      if (kind != Kind.REJECT) {
        if (amount == null) {
          invalid("amount", "amount is required");
        }
        PollenConsumptionPolicy.reservationGrams(
            amount, kind == Kind.CONFIRM ? "confirmedAmount" : "requestedAmount");
      } else if (comment == null || comment.isBlank()) {
        invalid("comment", "rejection reason is required");
      }
    }

    /** Checks the amendment replay before allowing the operation. */
    public void requireAmendmentReplay(Amend command, String actor) {
      if (kind != Kind.AMEND
          || !planId.equals(command.planId())
          || !clientKey.equals(command.operationId())
          || !reservationId.equals(command.reservationId())
          || !amount.equals(command.requestedAmount())
          || !comment.equals(command.reason())
          || !actorId.equals(actor)) {
        invalid("operationId", "amendment key cannot be reused with a changed payload");
      }
    }

    /** Checks for same input before allowing the operation. */
    public void requireSameInput(Payload other) {
      if (kind != other.kind
          || !planId.equals(other.planId)
          || !clientKey.equals(other.clientKey)
          || !Objects.equals(reservationId, other.reservationId)
          || !Objects.equals(amount, other.amount)
          || !Objects.equals(comment, other.comment)
          || !actorId.equals(other.actorId)) {
        invalid("requestId", "operation key cannot be reused with a changed payload");
      }
    }
  }

  /** Initializes the pollen intent and validates its inputs. */
  public PollenIntent {
    Objects.requireNonNull(id);
    Objects.requireNonNull(payload);
    Objects.requireNonNull(state);
    Objects.requireNonNull(createdAt);
    boolean known = state == State.RECEIVED || state == State.APPLIED || state == State.OBSOLETE;
    if (known != (receipt != null)) {
      invalid("operation", "receipt and operation state disagree");
    }
    if ((state == State.DENIED) != (denialField != null && !denialField.isBlank())) {
      invalid("operation", "denial and operation state disagree");
    }
    if (state != State.DENIED && denialField != null) {
      invalid("operation", "only denied operations contain denial evidence");
    }
    if (receipt != null) {
      validateReceipt(payload, receipt);
    }
  }

  /** Reports whether the pollen intent is unresolved. */
  public boolean unresolved() {
    return state == State.DISPATCHED || state == State.UNKNOWN || state == State.RECEIVED;
  }

  /** Returns the next the step. */
  public Step nextStep() {
    return switch (state) {
      case DISPATCHED, UNKNOWN -> Step.RECONCILE;
      case RECEIVED -> Step.APPLY;
      case APPLIED -> Step.RETURN;
      case OBSOLETE -> Step.OBSOLETE;
      case DENIED -> Step.DENIED;
    };
  }

  /** Returns the uncertain. */
  public PollenIntent uncertain() {
    return unresolved() && receipt == null
        ? new PollenIntent(id, payload, State.UNKNOWN, null, null, createdAt)
        : this;
  }

  /** Returns the received. */
  public PollenIntent received(ReservationReceipt result) {
    validateReceipt(payload, result);
    if (receipt != null) {
      if (!receipt.equals(result)) {
        invalid("operation", "known receipt cannot change");
      }
      return this;
    }
    if (!unresolved()) {
      invalid("operation", "terminal operation cannot acquire another result");
    }
    return new PollenIntent(id, payload, State.RECEIVED, result, null, createdAt);
  }

  /** Returns the applied. */
  public PollenIntent applied(long currentRevision, boolean terminalSeason) {
    if (state != State.RECEIVED) {
      invalid("operation", "receipt must be recorded before local application");
    }
    return new PollenIntent(
        id,
        payload,
        currentRevision == payload.materialRevision && !terminalSeason
            ? State.APPLIED
            : State.OBSOLETE,
        receipt,
        null,
        createdAt);
  }

  /** Reports whether the pollen intent matches explicit rejection. */
  public boolean matchesExplicitRejection() {
    return payload.kind() == Kind.REJECT
        && receipt != null
        && receipt.status() == PollenReservationStatus.REJECTED
        && payload.actorId().equals(receipt.confirmedBy())
        && payload.comment().equals(receipt.comment());
  }

  /** Returns the audit action. */
  public Optional<com.seasonplan.audit.api.AuditAction> auditAction() {
    if (receipt == null) {
      return Optional.empty();
    }
    if (payload.kind() == Kind.AMEND) {
      return Optional.of(com.seasonplan.audit.api.AuditAction.POLLEN_RESERVATION_AMENDED);
    }
    return switch (receipt.status()) {
      case CONFIRMED ->
          Optional.of(com.seasonplan.audit.api.AuditAction.POLLEN_RESERVATION_CONFIRMED);
      case REJECTED ->
          Optional.of(com.seasonplan.audit.api.AuditAction.POLLEN_RESERVATION_REJECTED);
      case PENDING -> Optional.empty();
    };
  }

  /** Returns the denied. */
  public PollenIntent denied(String field) {
    if (receipt != null || !unresolved()) {
      invalid("operation", "known outcome cannot be replaced with denial");
    }
    return new PollenIntent(
        id, payload, State.DENIED, null, Objects.requireNonNull(field), createdAt);
  }

  private static void validateReceipt(Payload payload, ReservationReceipt result) {
    boolean replacement =
        payload.amendment() != null
            && payload.amendment().mode() == AmendmentMode.ATOMIC_PENDING_REPLACEMENT;
    if (!payload.planId.equals(result.seasonPlanId())
        || (payload.reservationId != null
            && payload.reservationId.equals(result.id()) == replacement)) {
      invalid("reservation", "provider returned a different agreement identity");
    }
    if (payload.kind() == Kind.AMEND
        && (result.status() != PollenReservationStatus.PENDING
            || !result.requestedAmount().equals(payload.amount()))) {
      invalid("reservation", "provider did not return the requested pending amendment");
    }
    if (payload.kind == Kind.CONFIRM && result.status() != PollenReservationStatus.CONFIRMED
        || payload.kind == Kind.REJECT && result.status() != PollenReservationStatus.REJECTED) {
      invalid("reservation", "provider returned a different decision");
    }
  }

  private static void invalid(String field, String reason) {
    throw new DomainValidationException(Map.of(field, List.of(reason)));
  }
}
