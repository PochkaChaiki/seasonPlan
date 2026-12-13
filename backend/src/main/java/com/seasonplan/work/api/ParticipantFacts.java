package com.seasonplan.work.api;

import com.seasonplan.shared.domain.TimeWindow;
import java.util.*;

/** Provisioned operational facts, never inferred from access roles. */
public record ParticipantFacts(
    String id, String displayName, Set<String> talents, List<TimeWindow> availability) {
  public ParticipantFacts {
    talents = Set.copyOf(talents);
    availability = List.copyOf(availability);
  }
}
