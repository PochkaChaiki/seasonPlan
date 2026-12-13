package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.reference.api.ReferenceData;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class ReferenceController {
  private final ReferenceData data;

  public ReferenceController(ReferenceData data) {
    this.data = data;
  }

  @GetMapping("/reference/territory-evidence")
  public List<ReferenceData.TerritoryEvidence> territories(
      @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
    return data.territories(limit, offset);
  }

  @PostMapping("/reference/calendar-validations")
  public ReferenceData.Receipt validate(
      @RequestBody com.seasonplan.reference.api.CalendarRequest request) {
    return data.evaluate(request);
  }

  @GetMapping("/reference/metrics")
  public List<ReferenceData.MetricDescriptor> metrics() {
    return data.metrics().stream()
        .map(metric -> new ReferenceData.MetricDescriptor(metric.key(), metric.unit()))
        .toList();
  }

  @GetMapping("/reference/calendar-evidence/{id}")
  public ResponseEntity<ReferenceData.Receipt> evidence(@PathVariable UUID id) {
    return ResponseEntity.of(data.evidence(id));
  }
}
