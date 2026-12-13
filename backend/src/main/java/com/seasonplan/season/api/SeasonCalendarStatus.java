package com.seasonplan.season.api;

import java.util.List;
import java.util.UUID;

/** Current usability of the approval-linked calendar receipt, not a cached readiness decision. */
@FunctionalInterface
public interface SeasonCalendarStatus {
  record Assessment(UUID receiptId, List<String> blockers) {
    public Assessment {
      blockers = List.copyOf(blockers);
    }
  }

  Assessment inspect(UUID planId);
}
