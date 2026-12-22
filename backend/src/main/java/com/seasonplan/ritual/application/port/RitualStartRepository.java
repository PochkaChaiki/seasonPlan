package com.seasonplan.ritual.application.port;

import com.seasonplan.ritual.api.RitualCommands.Started;
import java.util.Optional;
import java.util.UUID;

/** Stores immutable launch receipts keyed by command operation ID. */
public interface RitualStartRepository {
  /** Finds the started by operation ID. */
  Optional<Started> find(UUID operationId);

  /** Resolves the started for the supplied session. */
  Optional<Started> forSession(UUID sessionId);

  /** Inserts the receipt. */
  default void insert(Started receipt) {
    insert(receipt, null);
  }

  /** Inserts the receipt. */
  void insert(Started receipt, UUID chiefSanctionId);

  /** Reports whether the ritual start is used chief sanction. */
  boolean usedChiefSanction(UUID sanctionId);

  /** Reports whether the ritual start has a chief sanction. */
  boolean hasChiefSanction(UUID sessionId);
}
