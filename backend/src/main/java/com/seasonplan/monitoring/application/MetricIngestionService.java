package com.seasonplan.monitoring.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.application.port.ClimateMetricRepository;
import com.seasonplan.monitoring.application.port.MeasurementEvidenceRepository;
import com.seasonplan.monitoring.application.port.MetricAssessmentPolicy;
import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.monitoring.domain.MeasurementRules;
import com.seasonplan.monitoring.domain.MetricReactionPolicy;
import com.seasonplan.response.api.MetricReactions;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Coordinates metric ingestion operations. */
public final class MetricIngestionService implements MetricIngestion {
  private final SeasonQueries seasons;
  private final ClimateMetricRepository metrics;
  private final MeasurementEvidenceRepository evidence;
  private final MetricReactions reactions;
  private final CommandTransaction tx;
  private final AuditTrail audit;
  private final Clock clock;
  private final MetricAssessmentPolicy policy;

  /** Creates a metric ingestion service with its required collaborators. */
  public MetricIngestionService(
      SeasonQueries seasons,
      ClimateMetricRepository metrics,
      MeasurementEvidenceRepository evidence,
      MetricReactions reactions,
      CommandTransaction tx,
      AuditTrail audit,
      Clock clock,
      MetricAssessmentPolicy policy) {
    this.seasons = seasons;
    this.metrics = metrics;
    this.evidence = evidence;
    this.reactions = reactions;
    this.tx = tx;
    this.audit = audit;
    this.clock = clock;
    this.policy = policy;
  }

  /** Records the plan. */
  public Fact record(UUID plan, Observation input, CurrentActor actor) {
    LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.RECORD_MEASUREMENT);
    policy.requireAvailable();
    return tx.execute(plan, () -> inside(plan, input, actor));
  }

  /** Imports the metrics. */
  public List<Fact> importMetrics(UUID plan, Batch batch, CurrentActor actor) {
    LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.IMPORT_MEASUREMENTS);
    policy.requireAvailable();
    return tx.execute(
        plan, () -> batch.observations().stream().map(o -> inside(plan, o, actor)).toList());
  }

  private Fact inside(UUID planId, Observation input, CurrentActor actor) {
    var plan = seasons.get(planId);
    MeasurementRules.requireTerritory(plan, input);
    var definition = ClimateMetric.definitionFor(input.metric(), input.unit());
    var prior = metrics.byImportKey(input.source(), input.eventId());
    if (prior.isPresent()) {
      var metric = prior.get();
      metric.requireSameObservation(planId, definition, input.value(), input.observedAt());
      var receipt =
          evidence
              .find(metric.id())
              .orElseThrow(
                  () ->
                      new IllegalArgumentException(
                          "historical observation has no trusted ingestion provenance"));
      MeasurementRules.requireReplay(receipt, input, actor.userId().toString());
      return new Fact(metric, receipt);
    }
    MetricReactionPolicy.requireRecordingState(plan.status());
    UUID id = UUID.randomUUID();
    var now = clock.instant();
    var decision = policy.evaluate(plan, input, id, now, actor);
    var metric =
        new ClimateMetric(
            id,
            planId,
            input.source(),
            input.eventId(),
            definition,
            input.value(),
            decision.target(),
            decision.tolerance(),
            decision.score(),
            input.observedAt(),
            decision.deviating(),
            decision.critical());
    var receipt =
        new Evidence(
            id,
            input,
            now,
            actor.userId().toString(),
            plan.materialRevision(),
            decision.ruleVersion(),
            decision.policyVersion());
    metrics.save(metric);
    evidence.insert(receipt);
    if (decision.enterCorrection()) {
      var trigger =
          new MetricReactions.CorrectionTrigger(
              receipt.targetRevision(), receipt.ruleVersion(), receipt.policyVersion());
      reactions.react(planId, id, decision.reaction(), trigger, receipt.actorId());
    } else {
      reactions.react(planId, id, decision.reaction(), receipt.actorId());
    }
    audit.appendForObject(
        planId,
        id.toString(),
        AuditAction.CLIMATE_METRIC_RECORDED,
        actor.userId().toString(),
        id.toString());
    return new Fact(metric, receipt);
  }

  /** Returns the history for metric ingestion. */
  public List<Fact> history(UUID plan) {
    seasons.get(plan);
    return metrics.forPlan(plan).stream()
        .map(m -> new Fact(m, evidence.find(m.id()).orElse(null)))
        .toList();
  }
}
