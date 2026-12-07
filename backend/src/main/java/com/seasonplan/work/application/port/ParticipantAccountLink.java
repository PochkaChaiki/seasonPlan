package com.seasonplan.work.application.port;

import java.util.Optional;
import java.util.UUID;

/** Trusted, provisioned linkage. Caller-provided participant names are never account evidence. */
public interface ParticipantAccountLink {
    Optional<String> participantForAccount(UUID accountId);
    Optional<UUID> accountForParticipant(String participantId);
    void recordConfirmation(UUID assignmentId, UUID accountId, java.time.Instant confirmedAt);
}
