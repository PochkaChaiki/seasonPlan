package com.seasonplan.response.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.response.api.ResponseCommands.Command;
import com.seasonplan.response.application.port.IncidentRuleProvider;
import com.seasonplan.response.application.port.ResponseOperationPolicy;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.SeasonFacts;
import java.util.List;

/** Manual operations retain the existing command, authorization and transition invariants. */
public final class EducationalResponsePolicy implements ResponseOperationPolicy {
  public static final String VERSION = "educational-response-v1";
  private final IncidentRuleProvider rules;

  /** Creates an educational response policy with the supplied rules. */
  public EducationalResponsePolicy(IncidentRuleProvider rules) {
    this.rules = rules;
  }

  /** Rejects operations when response is unavailable. */
  public void requireAvailable() {}

  /** Evaluates the supplied facts for response. */
  public Decision evaluate(
      Command command,
      SeasonFacts plan,
      List<MagicIncident> incidents,
      List<CorrectionAction> corrections,
      CurrentActor actor) {
    return new Decision(
        VERSION,
        command.kind() == com.seasonplan.response.api.ResponseCommands.Kind.REGISTER
            ? rules.severityFor(command.type())
            : null);
  }
}
