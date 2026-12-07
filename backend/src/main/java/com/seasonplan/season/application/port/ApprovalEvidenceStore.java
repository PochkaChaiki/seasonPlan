package com.seasonplan.season.application.port;

import com.seasonplan.season.api.SeasonApprovalEvidence.CalendarRenewal;
import com.seasonplan.season.api.SeasonApprovalEvidence.ConditionReceipt;
import com.seasonplan.season.api.SeasonApprovalEvidence.LaunchSanction;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApprovalEvidenceStore {
    List<ConditionReceipt> conditions(UUID approvalId);
    void append(ConditionReceipt receipt);
    Optional<CalendarRenewal> latestCalendar(UUID approvalId);
    void append(CalendarRenewal renewal);
    Optional<LaunchSanction> sanction(UUID id);
    Optional<LaunchSanction> latestSanction(UUID approvalId);
    void append(LaunchSanction sanction);
}
