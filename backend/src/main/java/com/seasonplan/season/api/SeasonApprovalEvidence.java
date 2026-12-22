package com.seasonplan.season.api;

import com.seasonplan.identity.api.CurrentActor;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Evidence attached to the current, immutable approval, not to a mutable edit token. */
public interface SeasonApprovalEvidence {
  /** Recorded outcome of condition. */
  record ConditionReceipt(
      UUID approvalId,
      String conditionKey,
      String evidenceReference,
      String policyVersion,
      UUID actorId,
      Instant recordedAt) {}

  /** Calendar renewal for season approval evidence. */
  record CalendarRenewal(
      UUID approvalId,
      UUID previousReceiptId,
      UUID receiptId,
      String policyVersion,
      UUID actorId,
      Instant recordedAt) {}

  /** Launch sanction for season approval evidence. */
  record LaunchSanction(
      UUID id,
      UUID planId,
      UUID approvalId,
      long materialRevision,
      UUID actorId,
      Instant recordedAt) {}

  /** Returns the satisfy. */
  ConditionReceipt satisfy(
      UUID planId, long revision, String key, String evidenceReference, CurrentActor actor);

  /** Renews the calendar. */
  CalendarRenewal renewCalendar(UUID planId, long revision, CurrentActor actor);

  /** Returns the sanction. */
  LaunchSanction sanction(UUID planId, long revision, UUID operationId, CurrentActor actor);

  /** Returns the valid conditions. */
  List<ConditionReceipt> validConditions(UUID planId);

  /** Returns the current sanction. */
  Optional<LaunchSanction> currentSanction(UUID planId, long revision);
}
