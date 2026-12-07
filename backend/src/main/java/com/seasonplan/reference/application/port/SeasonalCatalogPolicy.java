package com.seasonplan.reference.application.port;

import com.seasonplan.reference.domain.ExecutionRuleSnapshot.SeasonRequirements;
import java.util.Map;

/** Approved category and role requirements, versioned independently from metric and ritual settings. */
@FunctionalInterface
public interface SeasonalCatalogPolicy {
    record Catalog(String version, Map<String, SeasonRequirements> seasons) {
        public Catalog {
            if (version == null || version.isBlank()) throw new IllegalArgumentException("seasonal catalog version required");
            seasons = Map.copyOf(seasons);
        }
    }
    Catalog current();
}
