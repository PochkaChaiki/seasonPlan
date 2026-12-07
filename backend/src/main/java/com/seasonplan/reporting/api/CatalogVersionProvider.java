package com.seasonplan.reporting.api;

import java.util.UUID;

public interface CatalogVersionProvider {
    String forPlan(UUID planId);
}
