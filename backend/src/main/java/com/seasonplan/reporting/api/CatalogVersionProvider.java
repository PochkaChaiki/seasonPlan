package com.seasonplan.reporting.api;

import java.util.UUID;

/** Supplies catalog version to callers. */
public interface CatalogVersionProvider {
  /** Resolves the catalog version for the supplied plan. */
  String forPlan(UUID planId);
}
