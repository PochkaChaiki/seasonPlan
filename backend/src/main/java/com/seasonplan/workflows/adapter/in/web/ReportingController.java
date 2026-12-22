package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.reporting.api.SeasonReporting;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for reporting. */
@RestController
@PreAuthorize("isAuthenticated()")
@RequestMapping("/season-plans/{plan}/reports")
public class ReportingController {
  private final SeasonReporting reports;
  private final CurrentActorProvider actors;

  /** Creates a reporting controller from the supplied reports and actors. */
  public ReportingController(SeasonReporting reports, CurrentActorProvider actors) {
    this.reports = reports;
    this.actors = actors;
  }

  /** Generate for reporting controller. */
  public record Generate(String title) {}

  /** Generates the season report. */
  @PostMapping
  public SeasonReport generate(@PathVariable UUID plan, @RequestBody Generate body) {
    return reports.generate(plan, body.title(), actors.currentActor());
  }

  /** Returns the presentation. */
  @PostMapping("/presentation")
  public SeasonReport presentation(
      @PathVariable UUID plan, @RequestBody SeasonReporting.Presentation body) {
    return reports.present(plan, body, actors.currentActor());
  }

  /** Approves the reporting. */
  @PostMapping("/{report}/approve")
  public SeasonReport approve(@PathVariable UUID plan, @PathVariable UUID report) {
    return reports.approve(plan, report, actors.currentActor());
  }

  /** Archives the reporting. */
  @PostMapping("/archive")
  public SeasonFacts archive(@PathVariable UUID plan) {
    return reports.archive(plan, actors.currentActor());
  }

  /** Returns the history for reporting. */
  @GetMapping
  public List<SeasonReport> history(@PathVariable UUID plan) {
    return reports.history(plan, actors.currentActor());
  }

  /** Returns the version identifier for reporting. */
  @GetMapping("/versions/{version}")
  public SeasonReport version(@PathVariable UUID plan, @PathVariable int version) {
    return reports.version(plan, version, actors.currentActor());
  }

  /** Returns the comparison for reporting. */
  @GetMapping("/comparison")
  public List<SeasonReport> comparison(@PathVariable UUID plan) {
    return reports.comparison(plan, actors.currentActor());
  }

  /** Returns the KPIs. */
  @GetMapping("/versions/{version}/kpis")
  public SeasonReport.Kpis kpis(@PathVariable UUID plan, @PathVariable int version) {
    return reports.kpis(plan, version, actors.currentActor());
  }

  /** Exports the reporting in the requested format. */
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
