package com.seasonplan.reference.api;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Proposed provider evidence; scope is the complete canonical request, not just territory names.
 */
public record CalendarEvidence(
    String contractVersion,
    String ruleVersion,
    String snapshotId,
    CalendarRequest request,
    Instant issuedAt,
    Instant validFrom,
    Instant validUntil,
    List<String> findings) {
  /** Initializes the calendar evidence and validates its inputs. */
  public CalendarEvidence {
    for (String value : List.of(contractVersion, ruleVersion, snapshotId)) {
      if (value.isBlank()) {
        throw new IllegalArgumentException("calendar identity required");
      }
    }
    Objects.requireNonNull(request);
    Objects.requireNonNull(issuedAt);
    Objects.requireNonNull(validFrom);
    Objects.requireNonNull(validUntil);
    findings = List.copyOf(findings);
    if (!validFrom.isBefore(validUntil)) {
      throw new IllegalArgumentException("calendar interval invalid");
    }
  }

  /** Rejects a missing or invalid scope. */
  public void requireScope(CalendarRequest input, Instant now) {
    if (!contractVersion.equals("calendar-v1-proposed")
        || !request.equals(input)
        || issuedAt.isAfter(now)
        || now.isBefore(validFrom)
        || !now.isBefore(validUntil)) {
      throw new IllegalArgumentException("calendar evidence scope or validity invalid");
    }
  }
}
