package com.seasonplan.reference.api;

import java.time.Instant;
import java.util.*;

public interface ReferenceData {
  /**
   * Historical provider-validated territory identity, not an independent authoritative directory.
   */
  record TerritoryEvidence(
      String id, String ruleVersion, String snapshotId, Instant validUntil, UUID evidenceId) {}

  List<TerritoryEvidence> territories(int limit, int offset);

  record MetricDescriptor(String key, String unit) {}

  record Receipt(UUID id, CalendarEvidence evidence, String policyVersion, Instant receivedAt) {
    public Receipt {
      Objects.requireNonNull(id);
      Objects.requireNonNull(evidence);
      Objects.requireNonNull(receivedAt);
      if (policyVersion == null || policyVersion.isBlank())
        throw new IllegalArgumentException("calendar policy version required");
    }
  }

  Receipt evaluate(CalendarRequest request);

  Optional<Receipt> evidence(UUID id);

  /** Checks the stored receipt against current approved policy without provider I/O or writes. */
  void requireCurrent(UUID id, CalendarRequest scope);

  List<MetricDefinition> metrics();
}
