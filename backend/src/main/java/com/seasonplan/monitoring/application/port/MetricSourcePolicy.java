package com.seasonplan.monitoring.application.port;

import com.seasonplan.identity.api.CurrentActor;
import java.util.UUID;

/** Approved source routing and constrained system identity; never selected by HTTP input. */
public interface MetricSourcePolicy {
  /** Returns the version identifier for metric source. */
  String version();

  /** Authorizes the metric source. */
  CurrentActor authorize(UUID plan, String source);
}
