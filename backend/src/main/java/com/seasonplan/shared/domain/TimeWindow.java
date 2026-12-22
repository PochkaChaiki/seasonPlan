package com.seasonplan.shared.domain;

import java.time.LocalDateTime;

/** Immutable data describing time window. */
public record TimeWindow(LocalDateTime start, LocalDateTime end) {
  /** Reports whether the time window is overlaps. */
  public boolean overlaps(TimeWindow other) {
    return start != null
        && end != null
        && other.start != null
        && other.end != null
        && start.isBefore(other.end)
        && other.start.isBefore(end);
  }
}
