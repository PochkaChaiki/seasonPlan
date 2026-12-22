package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.reference.api.ReferenceData;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for reference. */
@RestController
@PreAuthorize("isAuthenticated()")
public class ReferenceController {
  private final ReferenceData data;

  /** Creates a reference controller with the supplied data. */
  public ReferenceController(ReferenceData data) {
    this.data = data;
  }

  /** Returns the territories. */
  @GetMapping("/reference/territory-evidence")
  public List<ReferenceData.TerritoryEvidence> territories(
      @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
    return data.territories(limit, offset);
  }

  /** Validates the reference. */
  @PostMapping("/reference/calendar-validations")
  public ReferenceData.Receipt validate(
      @RequestBody com.seasonplan.reference.api.CalendarRequest request) {
    return data.evaluate(request);
  }

  /** Returns the metrics. */
  @GetMapping("/reference/metrics")
  public List<ReferenceData.MetricDescriptor> metrics() {
    return data.metrics().stream()
        .map(metric -> new ReferenceData.MetricDescriptor(metric.key(), metric.unit()))
        .toList();
  }

  /** Returns the evidence for reference. */
  @GetMapping("/reference/calendar-evidence/{id}")
  public ResponseEntity<ReferenceData.Receipt> evidence(@PathVariable UUID id) {
    return ResponseEntity.of(data.evidence(id));
  }
}
