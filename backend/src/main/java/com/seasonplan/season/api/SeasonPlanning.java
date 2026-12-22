package com.seasonplan.season.api;

import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.domain.ApprovalCondition;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Public commands and queries for the implemented planning/preparation slice. */
public interface SeasonPlanning extends SeasonTemplates {
  /** Creates the draft. */
  SeasonFacts createDraft(SeasonDraft draft, ActorRole role, String actorId);

  /** Updates the draft. */
  SeasonFacts updateDraft(
      UUID id, UUID expectedVersion, SeasonDraft draft, ActorRole role, String actorId);

  /** Submits the for approval. */
  SeasonFacts submitForApproval(UUID id, ActorRole role, String actorId);

  /** Verifies the season planning. */
  SeasonFacts verify(UUID id, ActorRole role, String actorId);

  /** Approves the season planning. */
  SeasonFacts approve(UUID id, String comment, ActorRole role, String actorId);

  /** Approves the season planning. */
  SeasonFacts approve(
      UUID id, String comment, List<ApprovalCondition> conditions, ActorRole role, String actorId);

  /** Returns the season planning for revision. */
  SeasonFacts returnForRevision(UUID id, String comment, ActorRole role, String actorId);

  /** Returns the material history. */
  List<com.seasonplan.season.domain.MaterialRevision> materialHistory(UUID id, CurrentActor actor);

  /** Reviews the history. */
  List<AuditLogEntry> reviewHistory(UUID id, CurrentActor actor);

  /** Calculates the checklist. */
  Map<String, List<String>> calculateChecklist(UUID id);

  /** Completes the item. */
  SeasonFacts completeItem(UUID id, String key, ActorRole role, String actorId);

  /** Marks the season planning as ritual ready. */
  SeasonFacts markRitualReady(UUID id, ActorRole role, String actorId);

  /** Returns the season facts by ID. */
  SeasonFacts get(UUID id);

  /** Lists the plans. */
  List<SeasonFacts> listPlans();
}
