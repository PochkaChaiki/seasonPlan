package com.seasonplan.season.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The authoritative executable transition table for the SeasonPlan lifecycle.
 * Its business rationale, actors and guards are recorded in
 * docs/architecture/ST-00-specification-resolution.md.
 */
public enum SeasonPlanStatus {
    DRAFT,
    SUBMITTED,
    VERIFIED,
    APPROVED,
    RITUAL_READY,
    ACTIVE,
    CORRECTION,
    EMERGENCY,
    COMPLETED,
    ARCHIVED,
    CANCELLED;

    private static final Map<SeasonPlanStatus, Set<SeasonPlanStatus>> ALLOWED_TARGETS = allowedTargets();

    public boolean canTransitionTo(SeasonPlanStatus target) {
        return target != null && ALLOWED_TARGETS.get(this).contains(target);
    }

    private static Map<SeasonPlanStatus, Set<SeasonPlanStatus>> allowedTargets() {
        Map<SeasonPlanStatus, Set<SeasonPlanStatus>> targets = new EnumMap<>(SeasonPlanStatus.class);
        targets.put(DRAFT, EnumSet.of(SUBMITTED, CANCELLED));
        targets.put(SUBMITTED, EnumSet.of(VERIFIED, DRAFT, CANCELLED));
        targets.put(VERIFIED, EnumSet.of(APPROVED, DRAFT, CANCELLED));
        targets.put(APPROVED, EnumSet.of(RITUAL_READY, CANCELLED));
        targets.put(RITUAL_READY, EnumSet.of(ACTIVE, EMERGENCY, CANCELLED));
        targets.put(ACTIVE, EnumSet.of(COMPLETED, EMERGENCY, CANCELLED, CORRECTION));
        targets.put(CORRECTION, EnumSet.of(COMPLETED, EMERGENCY, CANCELLED, ACTIVE));
        // Operational transitions also require owner policy and current evidence.
        targets.put(EMERGENCY, EnumSet.of(ACTIVE, CORRECTION, CANCELLED));
        targets.put(CANCELLED, EnumSet.noneOf(SeasonPlanStatus.class));
        targets.put(COMPLETED, EnumSet.of(ARCHIVED));
        targets.put(ARCHIVED, EnumSet.noneOf(SeasonPlanStatus.class));
        return Map.copyOf(targets);
    }
}
