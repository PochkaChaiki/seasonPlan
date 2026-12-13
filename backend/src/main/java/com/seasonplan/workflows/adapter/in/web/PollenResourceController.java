package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.pollen.api.PollenResources;
import com.seasonplan.pollen.api.PollenResources.*;
import com.seasonplan.pollen.domain.PollenCapacity;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class PollenResourceController {
  private final PollenResources resources;
  private final CurrentActorProvider actors;
  private final PlanReadAccess access;

  public PollenResourceController(
      PollenResources resources, CurrentActorProvider actors, PlanReadAccess access) {
    this.resources = resources;
    this.actors = actors;
    this.access = access;
  }

  public record DemandBody(UUID operationId, long materialRevision) {}

  public record DemandResponse(
      UUID operationId,
      UUID planId,
      long materialRevision,
      Estimate estimate,
      UUID actorId,
      Instant calculatedAt,
      int historicalEvidenceCount) {}

  public record AmendmentBody(UUID operationId, BigDecimal requestedAmount, String reason) {}

  @PostMapping("/season-plans/{id}/pollen-demand")
  public DemandResponse calculate(@PathVariable UUID id, @RequestBody DemandBody body) {
    var result =
        resources.calculate(
            new Calculate(body.operationId(), id, body.materialRevision()), actors.currentActor());
    return new DemandResponse(
        result.command().operationId(),
        id,
        result.command().materialRevision(),
        result.estimate(),
        result.actorId(),
        result.calculatedAt(),
        result.input().history().size());
  }

  @PostMapping("/season-plans/{id}/pollen-reservations/{reservationId}/amend")
  public Amended amend(
      @PathVariable UUID id, @PathVariable UUID reservationId, @RequestBody AmendmentBody body) {
    return resources.amend(
        new Amend(body.operationId(), id, reservationId, body.requestedAmount(), body.reason()),
        actors.currentActor());
  }

  @GetMapping("/season-plans/{id}/pollen-resources")
  public Resources resources(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.POLLEN);
    return resources.resources(id);
  }

  @GetMapping("/season-plans/{id}/pollen-operations/{operationId}")
  public Operation operation(@PathVariable UUID id, @PathVariable UUID operationId) {
    access.require(id, PlanReadPolicy.Capability.POLLEN);
    return resources.operation(id, operationId);
  }

  @GetMapping("/pollen-capacity")
  public PollenCapacity capacity() {
    return resources.capacity();
  }
}
