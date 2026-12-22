package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.season.api.PlanVisibility;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonPlanning;
import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkPreparation;
import com.seasonplan.work.api.WorkTaskQueries;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for lifecycle. */
@RestController
@PreAuthorize("isAuthenticated()")
public class LifecycleController {
  private final SeasonPlanning seasonPlanService;
  private final PollenOperations pollenService;
  private final WorkPreparation magicTaskService;
  private final CurrentActorProvider currentActorProvider;
  private final PlanReadAccess readAccess;
  private final WorkTaskQueries taskQueries;

  /** Creates a lifecycle controller with its required collaborators. */
  public LifecycleController(
      SeasonPlanning seasonPlanService,
      PollenOperations pollenService,
      WorkPreparation magicTaskService,
      CurrentActorProvider currentActorProvider,
      PlanReadAccess readAccess,
      WorkTaskQueries taskQueries) {
    this.seasonPlanService = seasonPlanService;
    this.pollenService = pollenService;
    this.magicTaskService = magicTaskService;
    this.currentActorProvider = currentActorProvider;
    this.readAccess = readAccess;
    this.taskQueries = taskQueries;
  }

  /** Creates the plan. */
  @PostMapping("/season-plans")
  public ResponseEntity<SeasonPlanResponse> createPlan(@RequestBody SeasonPlanRequest request) {
    CurrentActor actor = actor();
    return editSnapshot(
        seasonPlanService.createDraft(
            request.toDraft(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.CREATE_DRAFT),
            actor.userId().toString()));
  }

  /** Updates the plan. */
  @PatchMapping("/season-plans/{id}")
  public ResponseEntity<SeasonPlanResponse> updatePlan(
      @PathVariable UUID id,
      @RequestHeader HttpHeaders headers,
      @RequestBody SeasonPlanRequest request) {
    CurrentActor actor = actor();
    var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.UPDATE_DRAFT);
    return editSnapshot(
        seasonPlanService.updateDraft(
            id,
            PlanEditPrecondition.parse(headers.get(HttpHeaders.IF_MATCH)),
            request.toDraft(),
            role,
            actor.userId().toString()));
  }

  /** Lists the plans. */
  @GetMapping("/season-plans")
  public List<SeasonPlanResponse> listPlans() {
    var visibility = PlanVisibility.forActor(readAccess.activeActor());
    visibility.requireDiscovery();
    return seasonPlanService.listPlans().stream()
        .filter(plan -> visibility.allows(plan.createdBy(), plan.status()))
        .map(this::toResponse)
        .toList();
  }

  /** Submits the lifecycle. */
  @PostMapping("/season-plans/{id}/submit")
  public SeasonPlanResponse submit(@PathVariable UUID id) {
    CurrentActor actor = actor();
    return toResponse(
        seasonPlanService.submitForApproval(
            id,
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.SUBMIT_PLAN),
            actor.userId().toString()));
  }

  /** Verifies the lifecycle. */
  @PostMapping("/season-plans/{id}/verify")
  public SeasonPlanResponse verify(@PathVariable UUID id) {
    CurrentActor actor = actor();
    return toResponse(
        seasonPlanService.verify(
            id,
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.VERIFY_PLAN),
            actor.userId().toString()));
  }

  /** Approves the lifecycle. */
  @PostMapping("/season-plans/{id}/approve")
  public SeasonPlanResponse approve(@PathVariable UUID id, @RequestBody DecisionRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        seasonPlanService.approve(
            id,
            request.comment(),
            request.conditions(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.APPROVE_PLAN),
            actor.userId().toString()));
  }

  /** Returns the lifecycle for revision. */
  @PostMapping("/season-plans/{id}/return")
  public SeasonPlanResponse returnForRevision(
      @PathVariable UUID id, @RequestBody DecisionRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        seasonPlanService.returnForRevision(
            id,
            request.comment(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.RETURN_PLAN),
            actor.userId().toString()));
  }

  /** Returns the plan. */
  @GetMapping("/season-plans/{id}")
  public ResponseEntity<SeasonPlanResponse> getPlan(@PathVariable UUID id) {
    readAccess.require(id, PlanReadPolicy.Capability.PLAN);
    return editSnapshot(seasonPlanService.get(id));
  }

  /** Returns the material history. */
  @GetMapping("/season-plans/{id}/material-history")
  public List<com.seasonplan.season.domain.MaterialRevision> materialHistory(
      @PathVariable UUID id) {
    return seasonPlanService.materialHistory(id, actor());
  }

  /** Suggests the templates. */
  @PostMapping("/season-plans/template-search")
  public com.seasonplan.season.api.SeasonTemplates.Suggestions suggestTemplates(
      @RequestBody SeasonPlanRequest request) {
    CurrentActor actor = actor();
    return seasonPlanService.suggestTemplates(
        request.toDraft(),
        LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.CREATE_DRAFT),
        actor.userId().toString());
  }

  /** Copies the draft. */
  @PostMapping("/season-plans/{id}/copy-draft")
  public ResponseEntity<SeasonPlanResponse> copyDraft(@PathVariable UUID id) {
    CurrentActor actor = actor();
    return editSnapshot(
        seasonPlanService.copyDraft(
            id,
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.CREATE_DRAFT),
            actor.userId().toString()));
  }

  /** Reviews the history. */
  @GetMapping("/season-plans/{id}/review-history")
  public List<com.seasonplan.audit.api.AuditLogEntry> reviewHistory(@PathVariable UUID id) {
    return seasonPlanService.reviewHistory(id, actor());
  }

  /** Returns the readiness for lifecycle. */
  @GetMapping("/season-plans/{id}/readiness")
  public ReadinessResponse readiness(@PathVariable UUID id) {
    readAccess.require(id, PlanReadPolicy.Capability.READINESS);
    Map<String, List<String>> errors = seasonPlanService.calculateChecklist(id);
    return toReadinessResponse(errors);
  }

  /** Completes the readiness checklist item. */
  @PostMapping("/season-plans/{id}/readiness-checklist/{key}/complete")
  public SeasonPlanResponse completeReadinessChecklistItem(
      @PathVariable UUID id, @PathVariable String key) {
    CurrentActor actor = actor();
    return toResponse(
        seasonPlanService.completeItem(
            id,
            key,
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.COMPLETE_CHECKLIST),
            actor.userId().toString()));
  }

  /** Requests the reservation. */
  @PostMapping("/season-plans/{id}/pollen-reservations")
  public PollenReservationResponse requestReservation(
      @PathVariable UUID id, @RequestBody ReservationRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        pollenService.requestReservation(
            id,
            request.requestId(),
            request.requestedAmount(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.REQUEST_POLLEN),
            actor.userId().toString()));
  }

  /** Confirms the reservation. */
  @PostMapping("/pollen-reservations/{id}/confirm")
  public PollenReservationResponse confirmReservation(
      @PathVariable UUID id, @RequestBody ReservationDecisionRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        pollenService.confirmReservation(
            id,
            request.confirmedAmount(),
            request.comment(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.CONFIRM_POLLEN),
            actor.userId().toString()));
  }

  /** Reconciles the pollen operation. */
  @PostMapping("/pollen-operations/{id}/reconcile")
  public PollenReservationResponse reconcilePollenOperation(@PathVariable UUID id) {
    CurrentActor actor = actor();
    return toResponse(
        pollenService.reconcileOperation(
            id,
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.REQUEST_POLLEN),
            actor.userId().toString()));
  }

  /** Rejects the reservation. */
  @PostMapping("/pollen-reservations/{id}/reject")
  public PollenReservationResponse rejectReservation(
      @PathVariable UUID id, @RequestBody DecisionRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        pollenService.rejectReservation(
            id,
            request.comment(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.REJECT_POLLEN),
            actor.userId().toString()));
  }

  /** Creates the task. */
  @PostMapping("/season-plans/{id}/tasks")
  public MagicTaskResponse createTask(
      @PathVariable UUID id, @RequestBody MagicTaskRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        magicTaskService.createTask(
            id,
            request.toDraft(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.CREATE_TASK),
            actor.userId().toString()));
  }

  /** Updates the task statuses. */
  @PostMapping("/season-plans/{id}/tasks/status")
  public List<MagicTaskResponse> updateTaskStatuses(
      @PathVariable UUID id, @RequestBody TaskStatusGroupRequest request) {
    CurrentActor actor = actor();
    return magicTaskService
        .updateTaskStatuses(
            id,
            request.taskIds(),
            request.status(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.UPDATE_TASK),
            actor.userId().toString())
        .stream()
        .map(this::toResponse)
        .toList();
  }

  /** Lists the tasks. */
  @GetMapping("/season-plans/{id}/tasks")
  public List<MagicTaskResponse> listTasks(@PathVariable UUID id) {
    readAccess.require(id, PlanReadPolicy.Capability.TASKS);
    return magicTaskService.listTasksBySeasonPlan(id).stream().map(this::toResponse).toList();
  }

  /** Updates the task. */
  @PatchMapping("/tasks/{id}")
  public MagicTaskResponse updateTask(
      @PathVariable UUID id, @RequestBody MagicTaskRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        magicTaskService.updateTask(
            id,
            request.toDraft(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.UPDATE_TASK),
            actor.userId().toString()));
  }

  /** Assigns the fairy. */
  @PostMapping("/tasks/{id}/assignments")
  public FairyAssignmentResponse assignFairy(
      @PathVariable UUID id, @RequestBody AssignmentRequest request) {
    CurrentActor actor = actor();
    return toResponse(
        magicTaskService.assignFairy(
            id,
            request.fairyId(),
            request.role(),
            request.talent(),
            request.status(),
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.ASSIGN_FAIRY),
            actor.userId().toString()));
  }

  /** Lists the assignments. */
  @GetMapping("/tasks/{id}/assignments")
  public List<FairyAssignmentResponse> listAssignments(@PathVariable UUID id) {
    try {
      readAccess.require(magicTaskService.get(id).seasonPlanId(), PlanReadPolicy.Capability.TASKS);
    } catch (AccessDeniedForRoleException denied) {
      return taskQueries.participantAssignments(id, readAccess.activeActor()).stream()
          .map(this::toResponse)
          .toList();
    }
    return magicTaskService.assignmentsForTask(id).stream().map(this::toResponse).toList();
  }

  /** Marks the lifecycle as ritual ready. */
  @PostMapping("/season-plans/{id}/mark-ritual-ready")
  public SeasonPlanResponse markRitualReady(@PathVariable UUID id) {
    CurrentActor actor = actor();
    return toResponse(
        seasonPlanService.markRitualReady(
            id,
            LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.MARK_RITUAL_READY),
            actor.userId().toString()));
  }

  private ResponseEntity<SeasonPlanResponse> editSnapshot(SeasonFacts plan) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .eTag(plan.editVersion().toString())
        .body(toResponse(plan));
  }

  private SeasonPlanResponse toResponse(SeasonFacts plan) {
    return SeasonPlanResponse.from(plan);
  }

  private PollenReservationResponse toResponse(ReservationFacts reservation) {
    return PollenReservationResponse.from(reservation);
  }

  private MagicTaskResponse toResponse(TaskFacts task) {
    return MagicTaskResponse.from(task);
  }

  private FairyAssignmentResponse toResponse(AssignmentFacts assignment) {
    return FairyAssignmentResponse.from(assignment);
  }

  private ReadinessResponse toReadinessResponse(Map<String, List<String>> errors) {
    return new ReadinessResponse(errors.isEmpty(), errors);
  }

  private CurrentActor actor() {
    return currentActorProvider.currentActor();
  }
}
