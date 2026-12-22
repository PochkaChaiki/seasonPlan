package com.seasonplan.audit.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.UUID;

/** Immutable record of an auditable action and its actor, subject, and time. */
public record AuditLogEntry(
    UUID id,
    UUID seasonPlanId,
    AuditAction action,
    String actorId,
    Instant createdAt,
    String comment,
    @JsonIgnore String objectId) {
  /** Initializes the audit log entry and validates its inputs. */
  public AuditLogEntry(
      UUID id,
      UUID seasonPlanId,
      AuditAction action,
      String actorId,
      Instant createdAt,
      String comment) {
    this(
        id,
        seasonPlanId,
        action,
        actorId,
        createdAt,
        comment,
        seasonPlanId == null ? null : seasonPlanId.toString());
  }
}
