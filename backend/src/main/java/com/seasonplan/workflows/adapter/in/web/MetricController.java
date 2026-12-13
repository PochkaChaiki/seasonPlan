package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.monitoring.api.MetricIngestion;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class MetricController {
  private final MetricIngestion ingestion;
  private final CurrentActorProvider actors;
  private final PlanReadAccess access;

  public MetricController(
      MetricIngestion ingestion, CurrentActorProvider actors, PlanReadAccess access) {
    this.ingestion = ingestion;
    this.actors = actors;
    this.access = access;
  }

  @PostMapping("/season-plans/{id}/measurements")
  public MetricIngestion.Fact record(
      @PathVariable UUID id, @RequestBody MetricIngestion.Observation input) {
    return ingestion.record(id, input, actors.currentActor());
  }

  @PostMapping("/season-plans/{id}/measurement-imports")
  public List<MetricIngestion.Fact> importMetrics(
      @PathVariable UUID id, @RequestBody MetricIngestion.Batch input) {
    return ingestion.importMetrics(id, input, actors.currentActor());
  }

  @GetMapping("/season-plans/{id}/measurements")
  public List<MetricIngestion.Fact> history(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.MEASUREMENTS);
    return ingestion.history(id);
  }
}
