package com.seasonplan.work.application.port;

import java.util.Optional;
import java.util.UUID;

/** Trusted, provisioned linkage. Caller-provided participant names are never account evidence. */
public interface ParticipantAccountLink {
  /** Returns the participant for account. */
  Optional<String> participantForAccount(UUID accountId);

  /** Returns the account for participant. */
  Optional<UUID> accountForParticipant(String participantId);

  /** Records the confirmation. */
  void recordConfirmation(UUID assignmentId, UUID accountId, java.time.Instant confirmedAt);
}
