package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.pollen.domain.ReservationReceipt;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Optional trusted protocol. Replacement atomically retires the old pending agreement; it is not a
 * second ordinary request.
 */
public interface PollenAmendmentClient {
  /** Capabilities for pollen amendment client. */
  record Capabilities(String version, Set<AmendmentMode> modes) {
    public Capabilities {
      if (version == null || version.isBlank() || version.length() > 200) {
        throw new IllegalArgumentException("Capability version required");
      }
      modes = Set.copyOf(modes);
    }
  }

  /** Inputs for pollen amendment client. */
  record Request(
      UUID providerOperationId,
      UUID planId,
      UUID originalReservationId,
      BigDecimal previousGrams,
      BigDecimal requestedGrams,
      String reason,
      String actorId,
      AmendmentMode mode,
      String capabilitiesVersion) {
    /** Preserves whole-gram callers while storing decimal evidence. */
    public Request(
        UUID providerOperationId,
        UUID planId,
        UUID originalReservationId,
        int previousGrams,
        int requestedGrams,
        String reason,
        String actorId,
        AmendmentMode mode,
        String capabilitiesVersion) {
      this(
          providerOperationId,
          planId,
          originalReservationId,
          BigDecimal.valueOf(previousGrams),
          BigDecimal.valueOf(requestedGrams),
          reason,
          actorId,
          mode,
          capabilitiesVersion);
    }

    /** Canonical exact grams keep provider replay comparisons independent of decimal scale. */
    public Request {
      previousGrams =
          com.seasonplan.pollen.domain.PollenConsumptionPolicy.reservationGrams(
              previousGrams, "previousGrams");
      requestedGrams =
          com.seasonplan.pollen.domain.PollenConsumptionPolicy.reservationGrams(
              requestedGrams, "requestedAmount");
    }
  }

  /** Recorded outcome of pollen amendment client. */
  record Receipt(
      UUID providerOperationId,
      UUID originalReservationId,
      AmendmentMode mode,
      String capabilitiesVersion,
      ReservationReceipt agreement) {}

  /** Returns the capabilities. */
  Capabilities capabilities();

  /** The provider applies only if the original remains pending and matches the captured grams. */
  Receipt amend(Request request);

  /** Exact operation receipt only. No result means unknown, not permission to redispatch. */
  Optional<Receipt> lookup(UUID providerOperationId);
}
