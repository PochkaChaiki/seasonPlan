package com.seasonplan.audit.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Detached audit records. No mutation is exposed to readers. */
public interface AuditQueries {
  /** Criteria for limiting audit queries results. */
  record Filter(
      UUID seasonPlanId,
      String objectId,
      String actorId,
      AuditAction action,
      Instant from,
      Instant to,
      int limit,
      int offset) {
    private static final Instant MIN_DATE = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_DATE = Instant.parse("9999-12-31T23:59:59.999999Z");

    public Filter {
      if (limit < 1
          || limit > 100
          || offset < 0
          || offset > 100_000
          || outOfRange(from)
          || outOfRange(to)
          || (from != null && to != null && !from.isBefore(to))
          || (objectId != null && (objectId.isBlank() || objectId.length() > 200))
          || (actorId != null && (actorId.isBlank() || actorId.length() > 120))) {
        throw new IllegalArgumentException("invalid audit query filter");
      }
    }

    private static boolean outOfRange(Instant instant) {
      return instant != null && (instant.isBefore(MIN_DATE) || instant.isAfter(MAX_DATE));
    }
  }

  /** Item for audit queries. */
  record Item(
      UUID id,
      UUID seasonPlanId,
      String objectId,
      AuditAction action,
      String actorId,
      Instant createdAt,
      String comment,
      String payloadHash) {}

  /** Page for audit queries. */
  record Page(List<Item> items, boolean hasMore) {
    public Page {
      items = List.copyOf(items);
    }
  }

  /** Searches for the audit matching the supplied criteria. */
  Page search(Filter filter);

  /** Searches the audit trail within the caller's authorized scope. */
  Page searchVisible(Filter filter, com.seasonplan.identity.api.CurrentActor actor);
}
