package com.seasonplan.work.api;

import com.seasonplan.shared.domain.TimeWindow;
import java.util.List;
import java.util.Set;

/** Provisioned operational facts, never inferred from access roles. */
public record ParticipantFacts(
    String id, String displayName, Set<String> talents, List<TimeWindow> availability) {
  /** Initializes the participant facts and validates its inputs. */
  public ParticipantFacts {
    talents = Set.copyOf(talents);
    availability = List.copyOf(availability);
  }
}
