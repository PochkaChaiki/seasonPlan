package com.seasonplan.response.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.response.api.ResponseCommands.Command;
import com.seasonplan.response.domain.*;
import com.seasonplan.season.api.SeasonFacts;
import java.util.*;

/**
 * Versioned classification, reachable responsible identity, mitigation and cancellation authority.
 */
public interface ResponseOperationPolicy {
  record Decision(String version, MagicIncident.Severity registrationSeverity) {
    public Decision {
      if (version == null || version.isBlank() || version.equals("UNAVAILABLE"))
        throw new IllegalArgumentException("approved response policy required");
    }
  }

  void requireAvailable();

  Decision evaluate(
      Command command,
      SeasonFacts plan,
      List<MagicIncident> incidents,
      List<CorrectionAction> corrections,
      CurrentActor actor);
}
