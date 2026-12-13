package com.seasonplan.season.api;

import com.seasonplan.identity.api.CurrentActor;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Evidence attached to the current, immutable approval, not to a mutable edit token. */
public interface SeasonApprovalEvidence {
  record ConditionReceipt(
      UUID approvalId,
      String conditionKey,
      String evidenceReference,
      String policyVersion,
      UUID actorId,
      Instant recordedAt) {}

  record CalendarRenewal(
      UUID approvalId,
      UUID previousReceiptId,
      UUID receiptId,
      String policyVersion,
      UUID actorId,
      Instant recordedAt) {}

  record LaunchSanction(
      UUID id,
      UUID planId,
      UUID approvalId,
      long materialRevision,
      UUID actorId,
      Instant recordedAt) {}

  ConditionReceipt satisfy(
      UUID planId, long revision, String key, String evidenceReference, CurrentActor actor);

  CalendarRenewal renewCalendar(UUID planId, long revision, CurrentActor actor);

  LaunchSanction sanction(UUID planId, long revision, UUID operationId, CurrentActor actor);

  List<ConditionReceipt> validConditions(UUID planId);

  Optional<LaunchSanction> currentSanction(UUID planId, long revision);
}
