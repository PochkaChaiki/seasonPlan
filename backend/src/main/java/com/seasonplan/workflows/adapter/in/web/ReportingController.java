package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.reporting.api.SeasonReporting;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
@RequestMapping("/season-plans/{plan}/reports")
public class ReportingController {
  private final SeasonReporting reports;
  private final CurrentActorProvider actors;

  public ReportingController(SeasonReporting reports, CurrentActorProvider actors) {
    this.reports = reports;
    this.actors = actors;
  }

  public record Generate(String title) {}

  @PostMapping
  public SeasonReport generate(@PathVariable UUID plan, @RequestBody Generate body) {
    return reports.generate(plan, body.title(), actors.currentActor());
  }

  @PostMapping("/presentation")
  public SeasonReport presentation(
      @PathVariable UUID plan, @RequestBody SeasonReporting.Presentation body) {
    return reports.present(plan, body, actors.currentActor());
  }

  @PostMapping("/{report}/approve")
  public SeasonReport approve(@PathVariable UUID plan, @PathVariable UUID report) {
    return reports.approve(plan, report, actors.currentActor());
  }

  @PostMapping("/archive")
  public SeasonFacts archive(@PathVariable UUID plan) {
    return reports.archive(plan, actors.currentActor());
  }

  @GetMapping
  public List<SeasonReport> history(@PathVariable UUID plan) {
    return reports.history(plan, actors.currentActor());
  }

  @GetMapping("/versions/{version}")
  public SeasonReport version(@PathVariable UUID plan, @PathVariable int version) {
    return reports.version(plan, version, actors.currentActor());
  }

  @GetMapping("/comparison")
  public List<SeasonReport> comparison(@PathVariable UUID plan) {
    return reports.comparison(plan, actors.currentActor());
  }

  @GetMapping("/versions/{version}/kpis")
  public SeasonReport.Kpis kpis(@PathVariable UUID plan, @PathVariable int version) {
    return reports.kpis(plan, version, actors.currentActor());
  }

  @GetMapping("/versions/{version}/export")
  public ResponseEntity<byte[]> export(
      @PathVariable UUID plan,
      @PathVariable int version,
      @RequestParam SeasonReporting.Format format) {
    var export = reports.export(plan, version, format, actors.currentActor());
    return ResponseEntity.ok()
        .header("Content-Type", export.contentType())
        .header("Content-Disposition", "attachment; filename=\"" + export.filename() + "\"")
        .body(export.content());
  }
}
