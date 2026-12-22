package com.seasonplan.season.api;

import java.util.List;
import java.util.UUID;

/** Current usability of the approval-linked calendar receipt, not a cached readiness decision. */
@FunctionalInterface
public interface SeasonCalendarStatus {
  /** Assessment for season calendar status. */
  record Assessment(UUID receiptId, List<String> blockers) {
    public Assessment {
      blockers = List.copyOf(blockers);
    }
  }

  /** Inspects the supplied facts for season calendar status. */
  Assessment inspect(UUID planId);
}
