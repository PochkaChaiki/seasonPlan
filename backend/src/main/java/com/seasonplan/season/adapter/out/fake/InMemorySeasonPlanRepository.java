package com.seasonplan.season.adapter.out.fake;

import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.SeasonPlan;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory implementation of season plan repository for local use and tests. */
public class InMemorySeasonPlanRepository implements SeasonPlanRepository {
  private final Map<UUID, com.seasonplan.season.domain.PlanningAcceptance> approvals =
      new ConcurrentHashMap<>();
  private final Map<UUID, com.seasonplan.season.domain.ReadinessEvidence> readiness =
      new ConcurrentHashMap<>();

  @Override
  public void recordAcceptance(com.seasonplan.season.domain.PlanningAcceptance acceptance) {
    if (acceptance.stage() == com.seasonplan.season.domain.PlanningAcceptance.Stage.APPROVED) {
      approvals.put(acceptance.planId(), acceptance);
    }
  }

  @Override
  public Optional<com.seasonplan.season.domain.PlanningAcceptance> approvedAcceptance(
      UUID id, long revision) {
    return Optional.ofNullable(approvals.get(id))
        .filter(value -> value.materialRevision() == revision);
  }

  @Override
  public void recordReadiness(com.seasonplan.season.domain.ReadinessEvidence evidence) {
    readiness.put(evidence.planId(), evidence);
  }

  private final Map<UUID, SeasonPlan> plans = new ConcurrentHashMap<>();
  private final Map<
          UUID, java.util.NavigableMap<Long, com.seasonplan.season.domain.MaterialRevision>>
      history = new ConcurrentHashMap<>();

  /** Single-threaded educational adapter; concurrent commands require the JDBC adapter. */
  @Override
  public void lockSeasonWindows() {}

  @Override
  public SeasonPlan save(SeasonPlan plan) {
    var entries = history.computeIfAbsent(plan.id(), key -> new java.util.TreeMap<>());
    var revision = plan.currentMaterialRevision();
    revision.requireConsistentWith(entries.isEmpty() ? null : entries.lastEntry().getValue());
    entries.putIfAbsent(plan.materialRevision(), revision);
    plan.restoreEditVersion(UUID.randomUUID());
    plans.put(plan.id(), copy(plan, entries.get(plan.materialRevision()).stamp()));
    return plan;
  }

  @Override
  public Optional<SeasonPlan> findById(UUID id) {
    return Optional.ofNullable(plans.get(id)).map(InMemorySeasonPlanRepository::copy);
  }

  @Override
  public List<SeasonPlan> findAll() {
    return plans.values().stream()
        .map(InMemorySeasonPlanRepository::copy)
        .sorted(
            Comparator.comparing(
                    SeasonPlan::updatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .reversed())
        .toList();
  }

  @Override
  public List<com.seasonplan.season.domain.MaterialRevision> materialHistory(UUID id) {
    var entries = history.get(id);
    return entries == null ? List.of() : List.copyOf(entries.values());
  }

  private static SeasonPlan copy(SeasonPlan plan) {
    return copy(plan, plan.materialRevisionStamp());
  }

  private static SeasonPlan copy(
      SeasonPlan plan, com.seasonplan.season.domain.MaterialRevisionStamp stamp) {
    var copy =
        SeasonPlan.rehydrate(
            plan.id(),
            plan.seasonType(),
            plan.targetTerritories(),
            plan.timeWindows(),
            plan.naturalPhenomenonParameters(),
            plan.targetClimateMetrics(),
            plan.status(),
            plan.approvalComment(),
            plan.readinessChecklist(),
            plan.createdBy(),
            plan.updatedBy(),
            plan.createdAt(),
            plan.updatedAt(),
            plan.approvalConditions(),
            stamp);
    if (plan.executionRules() != null) {
      copy.pinExecutionRules(plan.executionRules());
    }
    copy.setReadinessChecklist(
        plan.readinessChecklist().stream()
            .map(
                item -> new com.seasonplan.season.domain.ChecklistItem(item.key(), item.complete()))
            .toList());
    copy.setSchedule(plan.schedule());
    copy.restoreEditVersion(plan.editVersion());
    return copy;
  }
}
