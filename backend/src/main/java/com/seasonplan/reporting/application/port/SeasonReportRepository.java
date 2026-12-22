package com.seasonplan.reporting.application.port;

import com.seasonplan.reporting.domain.SeasonReport;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for season report records. */
public interface SeasonReportRepository {
  /** Returns the history for season report. */
  default List<SeasonReport> history(UUID planId) {
    throw new UnsupportedOperationException("history not implemented");
  }

  /** Returns the latest draft. */
  Optional<SeasonReport> latestDraft(UUID planId);

  /** Returns the latest approved. */
  Optional<SeasonReport> latestApproved(UUID planId);

  /** Returns the next the version. */
  int nextVersion(UUID planId);

  /** Replaces only the current DRAFT; never changes any approved snapshot. */
  void saveDraft(SeasonReport report);

  /** Append-only durable storage, atomically participating in CommandTransaction. */
  void appendApproved(SeasonReport report);

  /** Returns the approved for season type. */
  List<SeasonReport> approvedForSeasonType(String seasonType);
}
