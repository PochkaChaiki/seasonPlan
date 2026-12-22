package com.seasonplan.audit.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.audit.application.port.AuditLogRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Coordinates audit log operations. */
public class AuditLogService implements com.seasonplan.audit.api.AuditTrail {
  private final AuditLogRepository auditLogRepository;
  private final Clock clock;

  /** Creates an audit log service from the supplied audit log repository and clock. */
  public AuditLogService(AuditLogRepository auditLogRepository, Clock clock) {
    this.auditLogRepository = auditLogRepository;
    this.clock = clock;
  }

  /** Appends an audit entry for the specified season plan. */
  public AuditLogEntry append(
      UUID seasonPlanId, AuditAction action, String actorId, String comment) {
    AuditLogEntry entry =
        new AuditLogEntry(
            UUID.randomUUID(), seasonPlanId, action, actorId, clock.instant(), comment);
    return auditLogRepository.append(entry);
  }

  /** Replays preserve the originally appended record, including its timestamp. */
  public AuditLogEntry appendOnce(
      UUID eventId, UUID seasonPlanId, AuditAction action, String actorId, String comment) {
    return auditLogRepository.append(
        new AuditLogEntry(eventId, seasonPlanId, action, actorId, clock.instant(), comment));
  }

  /** Appends an audit entry associated with a specific object. */
  public AuditLogEntry appendForObject(
      UUID seasonPlanId, String objectId, AuditAction action, String actorId, String comment) {
    return appendOnceForObject(UUID.randomUUID(), seasonPlanId, objectId, action, actorId, comment);
  }

  /** Appends an object-level audit entry only once for its idempotency key. */
  public AuditLogEntry appendOnceForObject(
      UUID eventId,
      UUID seasonPlanId,
      String objectId,
      AuditAction action,
      String actorId,
      String comment) {
    return auditLogRepository.append(
        new AuditLogEntry(
            eventId, seasonPlanId, action, actorId, clock.instant(), comment, objectId));
  }

  /** Returns the audit entries associated with the specified season plan. */
  public List<AuditLogEntry> entriesFor(UUID seasonPlanId) {
    return auditLogRepository.entriesFor(seasonPlanId);
  }
}
