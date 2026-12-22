package com.seasonplan.season.application;

import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import com.seasonplan.season.api.SeasonCalendarStatus;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.SeasonPlan;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** Rechecks the exact approval-linked receipt; an unrelated validation never authorizes launch. */
public final class SeasonCalendarEvidence implements SeasonCalendarStatus {
  private final SeasonPlanRepository plans;
  private final Supplier<ReferenceData> reference;
  private final boolean required;
  private final boolean approvedCatalogRequired;
  private final com.seasonplan.season.application.port.ApprovalEvidenceStore approvalEvidence;

  /** Initializes the season calendar evidence and validates its inputs. */
  public SeasonCalendarEvidence(
      SeasonPlanRepository plans,
      Supplier<ReferenceData> reference,
      boolean required,
      boolean approvedCatalogRequired) {
    this(plans, reference, required, approvedCatalogRequired, null);
  }

  /** Initializes the season calendar evidence and validates its inputs. */
  public SeasonCalendarEvidence(
      SeasonPlanRepository plans,
      Supplier<ReferenceData> reference,
      boolean required,
      boolean approvedCatalogRequired,
      com.seasonplan.season.application.port.ApprovalEvidenceStore approvalEvidence) {
    this.approvalEvidence = approvalEvidence;
    this.plans = plans;
    this.reference = reference;
    this.required = required;
    this.approvedCatalogRequired = approvedCatalogRequired;
  }

  @Override
  public Assessment inspect(UUID planId) {
    var plan = ServiceSupport.plan(plans, planId);
    if (approvedCatalogRequired
        && (plan.executionRules() == null || !plan.executionRules().hasApprovedSeasonalCatalog())) {
      return new Assessment(null, List.of("seasonal-catalog"));
    }
    var id =
        plans
            .approvedAcceptance(planId, plan.materialRevision())
            .map(
                value ->
                    approvalEvidence == null
                        ? value.calendarReceiptId()
                        : approvalEvidence
                            .latestCalendar(value.editVersion())
                            .map(
                                com.seasonplan.season.api.SeasonApprovalEvidence.CalendarRenewal
                                    ::receiptId)
                            .orElse(value.calendarReceiptId()))
            .orElse(null);
    if (id == null) {
      return new Assessment(null, required ? List.of("calendar-evidence") : List.of());
    }
    try {
      reference.get().requireCurrent(id, scope(plan));
      return new Assessment(id, List.of());
    } catch (ReferenceUnavailableException | IllegalArgumentException failure) {
      return new Assessment(id, List.of("calendar-evidence"));
    }
  }

  static CalendarRequest scope(SeasonPlan plan) {
    var material = plan.materialSnapshot();
    return new CalendarRequest(
        material.seasonType(),
        material.targetTerritories(),
        material.timeWindows(),
        material.naturalPhenomenonParameters(),
        material.targetClimateMetrics(),
        material.schedule());
  }
}
