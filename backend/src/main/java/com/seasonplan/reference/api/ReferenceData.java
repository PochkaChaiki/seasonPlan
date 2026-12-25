package com.seasonplan.reference.api;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Capability boundary for reference data. */
public interface ReferenceData {
  /**
   * Historical provider-validated territory identity, not an independent authoritative directory.
   */
  record TerritoryEvidence(
      String id, String ruleVersion, String snapshotId, Instant validUntil, UUID evidenceId) {}

  /** Returns the territories. */
  List<TerritoryEvidence> territories(int limit, int offset);

  /** Metric descriptor for reference data. */
  record MetricDescriptor(String key, String unit) {}

  /** Recorded outcome of reference data. */
  record Receipt(UUID id, CalendarEvidence evidence, String policyVersion, Instant receivedAt) {
    public Receipt {
      Objects.requireNonNull(id);
      Objects.requireNonNull(evidence);
      Objects.requireNonNull(receivedAt);
      if (policyVersion == null || policyVersion.isBlank()) {
        throw new IllegalArgumentException("calendar policy version required");
      }
    }
  }

  /** Evaluates the supplied facts for reference data. */
  Receipt evaluate(CalendarRequest request);

  /** Applies the provider and freshness checks without storing or returning a receipt. */
  NaturalCalendarValidation.Preview preview(CalendarRequest request);

  /** Returns the evidence for reference data. */
  Optional<Receipt> evidence(UUID id);

  /** Checks the stored receipt against current approved policy without provider I/O or writes. */
  void requireCurrent(UUID id, CalendarRequest scope);

  /** Returns the metrics. */
  List<MetricDefinition> metrics();
}
