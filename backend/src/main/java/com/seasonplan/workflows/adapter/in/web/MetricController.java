package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.monitoring.api.MetricIngestion;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for metric. */
@RestController
@PreAuthorize("isAuthenticated()")
public class MetricController {
  private final MetricIngestion ingestion;
  private final CurrentActorProvider actors;
  private final PlanReadAccess access;

  /** Creates a metric controller with its required collaborators. */
  public MetricController(
      MetricIngestion ingestion, CurrentActorProvider actors, PlanReadAccess access) {
    this.ingestion = ingestion;
    this.actors = actors;
    this.access = access;
  }

  /** Records the ID. */
  @PostMapping("/season-plans/{id}/measurements")
  public MetricIngestion.Fact record(
      @PathVariable UUID id, @RequestBody MetricIngestion.Observation input) {
    return ingestion.record(id, input, actors.currentActor());
  }

  /** Imports the metrics. */
  @PostMapping("/season-plans/{id}/measurement-imports")
  public List<MetricIngestion.Fact> importMetrics(
      @PathVariable UUID id, @RequestBody MetricIngestion.Batch input) {
    return ingestion.importMetrics(id, input, actors.currentActor());
  }

  /** Returns the history for metric. */
  @GetMapping("/season-plans/{id}/measurements")
  public List<MetricIngestion.Fact> history(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.MEASUREMENTS);
    return ingestion.history(id);
  }
}
