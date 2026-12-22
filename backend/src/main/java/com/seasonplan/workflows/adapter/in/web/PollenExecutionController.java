package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.pollen.domain.PollenUsage;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** HTTP transport only. The pollen owner retains durable dispatch and reconciliation decisions. */
@RestController
@PreAuthorize("isAuthenticated()")
public class PollenExecutionController {
  private final PollenOperations pollen;
  private final CurrentActorProvider actors;
  private final PlanReadAccess access;

  /** Creates a pollen execution controller with its required collaborators. */
  public PollenExecutionController(
      PollenOperations pollen, CurrentActorProvider actors, PlanReadAccess access) {
    this.pollen = pollen;
    this.actors = actors;
    this.access = access;
  }

  /** HTTP request body for consumption. */
  public record ConsumptionBody(UUID eventId, BigDecimal grams) {}

  /** Returns the consume. */
  @PostMapping("/season-plans/{id}/pollen-consumption")
  public PollenUsage consume(@PathVariable UUID id, @RequestBody ConsumptionBody body) {
    var actor = actors.currentActor();
    return pollen.recordConsumption(
        id,
        body.eventId(),
        body.grams(),
        LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.RECORD_POLLEN_CONSUMPTION),
        actor.userId().toString());
  }

  /** Returns the usage. */
  @GetMapping("/season-plans/{id}/pollen-usage")
  public ResponseEntity<PollenUsage> usage(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.POLLEN);
    return ResponseEntity.of(pollen.usage(id));
  }

  /** Reconciles the consumption. */
  @PostMapping("/pollen-consumption-operations/{id}/reconcile")
  public PollenUsage reconcileConsumption(@PathVariable UUID id) {
    var actor = actors.currentActor();
    return pollen.reconcileConsumption(
        id,
        LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.RECORD_POLLEN_CONSUMPTION),
        actor.userId().toString());
  }
}
