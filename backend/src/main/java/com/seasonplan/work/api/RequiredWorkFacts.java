package com.seasonplan.work.api;

import java.util.UUID;

/** A null task ID denotes an absent required category, never fabricated historical work. */
public record RequiredWorkFacts(UUID taskId, String category, boolean complete) {}
