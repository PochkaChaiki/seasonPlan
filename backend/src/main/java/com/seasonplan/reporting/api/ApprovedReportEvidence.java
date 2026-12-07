package com.seasonplan.reporting.api;

import com.seasonplan.reporting.domain.SeasonReport;
import java.util.Optional;
import java.util.UUID;

/** Internal read of immutable approved snapshots; not a web authorization contract. */
@FunctionalInterface
public interface ApprovedReportEvidence {
    Optional<SeasonReport> latestApproved(UUID planId);
}
