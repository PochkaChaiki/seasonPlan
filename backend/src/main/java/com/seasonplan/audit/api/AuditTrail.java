package com.seasonplan.audit.api;

import java.util.List;
import java.util.UUID;

/** Appends audit entries and reads plan-scoped audit history. */
public interface AuditTrail {
  /** Appends an audit entry for the specified season plan. */
  AuditLogEntry append(UUID seasonPlanId, AuditAction action, String actorId, String comment);

  /** Appends an audit entry only if its idempotency key is new. */
  AuditLogEntry appendOnce(
      UUID eventId, UUID seasonPlanId, AuditAction action, String actorId, String comment);

  /** Appends an audit entry associated with a specific object. */
  AuditLogEntry appendForObject(
      UUID seasonPlanId, String objectId, AuditAction action, String actorId, String comment);

  /** Appends an object-level audit entry only once for its idempotency key. */
  AuditLogEntry appendOnceForObject(
      UUID eventId,
      UUID seasonPlanId,
      String objectId,
      AuditAction action,
      String actorId,
      String comment);

  /** Returns the audit entries associated with the specified season plan. */
  List<AuditLogEntry> entriesFor(UUID seasonPlanId);
}
