package com.seasonplan.season.application;

import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.SeasonDraft;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonPlanning;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.api.SeasonTemplates;
import com.seasonplan.season.domain.ApprovalCondition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Isolates immutable public inputs and snapshots command results directly, without rereading state.
 */
public final class SeasonPlanningFacade implements SeasonPlanning {
  private final SeasonPlanService service;
  private final SeasonQueries queries;

  /** Creates a season planning facade from the supplied service and queries. */
  public SeasonPlanningFacade(SeasonPlanService service, SeasonQueries queries) {
    this.service = service;
    this.queries = queries;
  }

  @Override
  public SeasonFacts createDraft(SeasonDraft draft, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(
        service.createDraft(SeasonFactMapper.draft(draft), role, actorId));
  }

  @Override
  public SeasonFacts updateDraft(
      UUID id, UUID expectedVersion, SeasonDraft draft, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(
        service.updateDraft(id, expectedVersion, SeasonFactMapper.draft(draft), role, actorId));
  }

  @Override
  public SeasonFacts submitForApproval(UUID id, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(service.submitForApproval(id, role, actorId));
  }

  @Override
  public SeasonFacts verify(UUID id, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(service.verify(id, role, actorId));
  }

  @Override
  public SeasonFacts approve(UUID id, String comment, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(service.approve(id, comment, role, actorId));
  }

  @Override
  public SeasonFacts approve(
      UUID id, String comment, List<ApprovalCondition> conditions, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(
        service.approve(
            id,
            comment,
            conditions == null ? null : Collections.unmodifiableList(new ArrayList<>(conditions)),
            role,
            actorId));
  }

  @Override
  public SeasonFacts returnForRevision(UUID id, String comment, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(service.returnForRevision(id, comment, role, actorId));
  }

  @Override
  public SeasonFacts copyDraft(UUID archivedId, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(service.copyDraft(archivedId, role, actorId));
  }

  @Override
  public SeasonTemplates.Suggestions suggestTemplates(
      SeasonDraft proposal, ActorRole role, String actorId) {
    return service.suggestTemplates(SeasonFactMapper.draft(proposal), role, actorId);
  }

  @Override
  public List<com.seasonplan.season.domain.MaterialRevision> materialHistory(
      UUID id, CurrentActor actor) {
    com.seasonplan.identity.api.LifecycleAccessPolicy.requireReviewHistory(
        actor, queries.get(id).createdBy());
    return queries.materialHistory(id);
  }

  @Override
  public List<AuditLogEntry> reviewHistory(UUID id, CurrentActor actor) {
    return List.copyOf(service.reviewHistory(id, actor));
  }

  @Override
  public Map<String, List<String>> calculateChecklist(UUID id) {
    var result = new LinkedHashMap<String, List<String>>();
    service.calculateChecklist(id).forEach((key, values) -> result.put(key, List.copyOf(values)));
    return Collections.unmodifiableMap(result);
  }

  @Override
  public SeasonFacts completeItem(UUID id, String key, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(service.completeItem(id, key, role, actorId));
  }

  @Override
  public SeasonFacts markRitualReady(UUID id, ActorRole role, String actorId) {
    return SeasonFactMapper.facts(service.markRitualReady(id, role, actorId));
  }

  @Override
  public SeasonFacts get(UUID id) {
    return queries.get(id);
  }

  @Override
  public List<SeasonFacts> listPlans() {
    return queries.listPlans();
  }
}
