package com.seasonplan.season.domain;

import java.util.UUID;

public record SeasonWindowCandidate(
    UUID id, SeasonPlanStatus status, MaterialParameters material) {}
