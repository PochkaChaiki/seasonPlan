package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.ReferenceData.Receipt;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for calendar evidence records. */
public interface CalendarEvidenceRepository {
  /** Returns the territories. */
  java.util.List<com.seasonplan.reference.api.ReferenceData.TerritoryEvidence> territories(
      int limit, int offset);

  /** Inserts the receipt. */
  void insert(Receipt receipt);

  /** Finds the receipt by ID. */
  Optional<Receipt> find(UUID id);
}
