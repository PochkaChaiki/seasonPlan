package com.seasonplan.response.application.port;

import com.seasonplan.response.domain.MagicIncident;

/** Supplies incident rule to callers. */
public interface IncidentRuleProvider {
  /** Returns the default severity for the supplied incident type. */
  MagicIncident.Severity severityFor(MagicIncident.Type type);
}
