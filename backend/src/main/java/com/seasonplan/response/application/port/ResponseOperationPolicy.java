package com.seasonplan.response.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.response.api.ResponseCommands.Command;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.SeasonFacts;
import java.util.List;

/**
 * Versioned classification, reachable responsible identity, mitigation and cancellation authority.
 */
public interface ResponseOperationPolicy {
  /** Outcome and supporting details of the response operation policy check. */
  record Decision(String version, MagicIncident.Severity registrationSeverity) {
    public Decision {
      if (version == null || version.isBlank() || version.equals("UNAVAILABLE")) {
        throw new IllegalArgumentException("approved response policy required");
      }
    }
  }

  /** Rejects operations when response operation is unavailable. */
  void requireAvailable();

  /** Evaluates the supplied facts for response operation. */
  Decision evaluate(
      Command command,
      SeasonFacts plan,
      List<MagicIncident> incidents,
      List<CorrectionAction> corrections,
      CurrentActor actor);
}
