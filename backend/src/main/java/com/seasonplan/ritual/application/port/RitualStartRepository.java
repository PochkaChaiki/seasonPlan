package com.seasonplan.ritual.application.port;

import com.seasonplan.ritual.api.RitualCommands.Started;
import java.util.*;

public interface RitualStartRepository {
  Optional<Started> find(UUID operationId);

  Optional<Started> forSession(UUID sessionId);

  default void insert(Started receipt) {
    insert(receipt, null);
  }

  void insert(Started receipt, UUID chiefSanctionId);

  boolean usedChiefSanction(UUID sanctionId);

  boolean hasChiefSanction(UUID sessionId);
}
