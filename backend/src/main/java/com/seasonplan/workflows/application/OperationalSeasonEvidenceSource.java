package com.seasonplan.workflows.application;

import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.pollen.api.PollenResources;
import com.seasonplan.response.api.ResponseQueries;
import com.seasonplan.ritual.api.RitualQueries;
import com.seasonplan.season.api.OperationalSeasonControl.Correction;
import com.seasonplan.season.api.OperationalSeasonControl.Evidence;
import com.seasonplan.season.api.OperationalSeasonControl.Incident;
import com.seasonplan.season.api.OperationalSeasonControl.Kind;
import com.seasonplan.season.api.OperationalSeasonControl.Reading;
import com.seasonplan.season.api.OperationalSeasonControl.ResourceClearance;
import com.seasonplan.season.api.OperationalSeasonControl.Ritual;
import java.util.UUID;

/** Supplies facts about operational season evidence. */
public final class OperationalSeasonEvidenceSource {
  private final MetricIngestion metrics;
  private final ResponseQueries response;
  private final RitualQueries rituals;
  private final PollenResources pollen;

  /** Initializes the operational season evidence source and validates its inputs. */
  public OperationalSeasonEvidenceSource(
      MetricIngestion metrics,
      ResponseQueries response,
      RitualQueries rituals,
      PollenResources pollen) {
    this.metrics = metrics;
    this.response = response;
    this.rituals = rituals;
    this.pollen = pollen;
  }

  /** Inspects the supplied facts for operational season evidence source. */
  public Evidence inspect(UUID planId, Kind kind) {
    var readings =
        metrics.history(planId).stream()
            .map(
                f -> {
                  var m = f.metric();
                  var e = f.evidence();
                  return new Reading(
                      m.id(),
                      e == null ? null : e.observation().territory(),
                      m.definition().key(),
                      m.definition().unit(),
                      m.value(),
                      m.target(),
                      m.observedAt(),
                      e == null ? null : e.targetRevision(),
                      e == null ? null : e.policyVersion(),
                      m.deviating(),
                      m.critical());
                })
            .toList();
    var incidents =
        response.incidentsForPlan(planId).stream()
            .map(
                i ->
                    new Incident(
                        i.id(),
                        i.type().name(),
                        i.severity().name(),
                        i.status().name(),
                        i.critical(),
                        i.cause(),
                        i.consequences()))
            .toList();
    var corrections =
        response.correctionsForPlan(planId).stream()
            .map(
                c ->
                    new Correction(
                        c.id(),
                        c.incidentId(),
                        c.status().name(),
                        c.description(),
                        c.owner(),
                        c.deadline()))
            .toList();
    var attempts =
        rituals.forPlan(planId).stream()
            .map(
                r ->
                    new Ritual(
                        r.id(), r.result() == null ? null : r.result().name(), r.completedAt()))
            .toList();
    var clearance =
        kind == Kind.CANCEL
            ? pollen
                .cancellationClearance(planId)
                .map(c -> new ResourceClearance(c.providerVersion(), c.receiptId(), c.clear()))
                .orElse(null)
            : null;
    return new Evidence(readings, incidents, corrections, attempts, clearance);
  }
}
