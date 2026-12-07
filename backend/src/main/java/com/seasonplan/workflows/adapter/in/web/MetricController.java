package com.seasonplan.workflows.adapter.in.web;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.identity.api.CurrentActorProvider;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.*;
@RestController
@PreAuthorize("isAuthenticated()")
public class MetricController {
 private final MetricIngestion ingestion;private final CurrentActorProvider actors;
 public MetricController(MetricIngestion ingestion,CurrentActorProvider actors) { this.ingestion=ingestion;this.actors=actors; }
 @PostMapping("/season-plans/{id}/measurements")
 public MetricIngestion.Fact record(@PathVariable UUID id,@RequestBody MetricIngestion.Observation input) { return ingestion.record(id,input,actors.currentActor()); }
 @PostMapping("/season-plans/{id}/measurement-imports")
 public List<MetricIngestion.Fact> importMetrics(@PathVariable UUID id,@RequestBody MetricIngestion.Batch input) { return ingestion.importMetrics(id,input,actors.currentActor()); }
 @GetMapping("/season-plans/{id}/measurements")
 public List<MetricIngestion.Fact> history(@PathVariable UUID id) { return ingestion.history(id); }
}
