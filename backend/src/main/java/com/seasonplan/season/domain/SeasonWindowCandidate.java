package com.seasonplan.season.domain;

import java.util.UUID;

/** Immutable data describing season window candidate. */
public record SeasonWindowCandidate(
    UUID id, SeasonPlanStatus status, MaterialParameters material) {}
