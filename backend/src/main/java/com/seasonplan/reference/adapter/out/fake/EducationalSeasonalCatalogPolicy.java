package com.seasonplan.reference.adapter.out.fake;

import com.seasonplan.reference.application.port.SeasonalCatalogPolicy;
import com.seasonplan.reference.domain.SeasonalRequirementsCatalog;

/** Deterministic seasonal catalog policy for the educational profile. */
public final class EducationalSeasonalCatalogPolicy implements SeasonalCatalogPolicy {
  @Override
  public Catalog current() {
    return new Catalog(
        SeasonalRequirementsCatalog.EDUCATIONAL_VERSION,
        SeasonalRequirementsCatalog.requirements());
  }
}
