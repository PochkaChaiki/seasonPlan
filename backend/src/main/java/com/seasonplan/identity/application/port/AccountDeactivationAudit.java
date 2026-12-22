package com.seasonplan.identity.application.port;

import java.util.UUID;

/** Appends the deactivation event in the enclosing account transaction. */
@FunctionalInterface
public interface AccountDeactivationAudit {
  /** Records the actor and the account that was disabled. */
  void append(UUID actorId, UUID accountId);
}
