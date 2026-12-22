package com.seasonplan.season.application.port;

import com.seasonplan.season.api.SeasonApprovalEvidence.CalendarRenewal;
import com.seasonplan.season.api.SeasonApprovalEvidence.ConditionReceipt;
import com.seasonplan.season.api.SeasonApprovalEvidence.LaunchSanction;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Stores and retrieves approval evidence. */
public interface ApprovalEvidenceStore {
  /** Returns the conditions. */
  List<ConditionReceipt> conditions(UUID approvalId);

  /** Appends the receipt. */
  void append(ConditionReceipt receipt);

  /** Appends the renewal. */
  void append(CalendarRenewal renewal);

  /** Appends the sanction. */
  void append(LaunchSanction sanction);

  /** Returns the latest calendar. */
  Optional<CalendarRenewal> latestCalendar(UUID approvalId);

  /** Returns the sanction. */
  Optional<LaunchSanction> sanction(UUID id);

  /** Returns the latest sanction. */
  Optional<LaunchSanction> latestSanction(UUID approvalId);
}
