package com.seasonplan.audit.application.port;

import com.seasonplan.audit.api.AuditLogEntry;
import java.util.List;
import java.util.UUID;

/** Persistence operations for audit log records. */
public interface AuditLogRepository {
  /**
   * Same event ID/content is idempotent and preserves the original timestamp; changed content must
   * fail.
   */
  AuditLogEntry append(AuditLogEntry entry);

  /** Returns the audit entries associated with the specified season plan. */
  List<AuditLogEntry> entriesFor(UUID seasonPlanId);
}
