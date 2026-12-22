package com.seasonplan.pollen.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Captured before dispatch, linked to the immutable accepted request; never inferred on provider
 * GET.
 */
public record ReservationBinding(
    UUID reservationId, UUID planId, long materialRevision, UUID requestOperationId) {
  /** Initializes the reservation binding and validates its inputs. */
  public ReservationBinding {
    Objects.requireNonNull(reservationId);
    Objects.requireNonNull(planId);
    Objects.requireNonNull(requestOperationId);
    if (materialRevision < 0) {
      throw new IllegalArgumentException("material revision must not be negative");
    }
  }

  /** Checks the request evidence before allowing the operation. */
  public void requireRequestEvidence(PollenIntent intent) {
    if (!requestOperationId.equals(intent.id())
        || (intent.payload().kind() != PollenIntent.Kind.REQUEST
            && !(intent.payload().kind() == PollenIntent.Kind.AMEND
                && intent.payload().amendment().mode()
                    == com.seasonplan.pollen.api.PollenResources.AmendmentMode
                        .ATOMIC_PENDING_REPLACEMENT))
        || !planId.equals(intent.payload().planId())
        || materialRevision != intent.payload().materialRevision()
        || intent.receipt() == null
        || !reservationId.equals(intent.receipt().id())) {
      throw new IllegalStateException("binding must reference matching accepted request evidence");
    }
  }
}
