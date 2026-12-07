package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.pollen.domain.ReservationReceipt;
import java.util.*;

/** Optional trusted protocol. Replacement atomically retires the old pending agreement; it is not a second ordinary request. */
public interface PollenAmendmentClient {
    record Capabilities(String version, Set<AmendmentMode> modes) {
        public Capabilities {
            if (version == null || version.isBlank() || version.length() > 200) throw new IllegalArgumentException("Capability version required");
            modes = Set.copyOf(modes);
        }
    }
    record Request(UUID providerOperationId, UUID planId, UUID originalReservationId, int previousGrams, int requestedGrams,
                   String reason, String actorId, AmendmentMode mode, String capabilitiesVersion) { }
    record Receipt(UUID providerOperationId, UUID originalReservationId, AmendmentMode mode, String capabilitiesVersion,
                   ReservationReceipt agreement) { }

    Capabilities capabilities();
    /** The provider applies only if the original remains pending and matches the captured grams. */
    Receipt amend(Request request);
    /** Exact operation receipt only. No result means unknown, not permission to redispatch. */
    Optional<Receipt> lookup(UUID providerOperationId);
}
