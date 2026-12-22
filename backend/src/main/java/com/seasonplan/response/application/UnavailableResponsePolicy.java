package com.seasonplan.response.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.api.ResponsePolicyUnavailableException;
import com.seasonplan.response.application.port.ResponseOperationPolicy;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.SeasonFacts;
import java.util.List;

/** Fail-closed fallback when response policy is not configured. */
public final class UnavailableResponsePolicy implements ResponseOperationPolicy {
  /** Rejects operations when response is unavailable. */
  public void requireAvailable() {
    throw new ResponsePolicyUnavailableException();
  }

  /** Evaluates the supplied facts for response. */
  public Decision evaluate(
      ResponseCommands.Command command,
      SeasonFacts plan,
      List<MagicIncident> incidents,
      List<CorrectionAction> corrections,
      CurrentActor actor) {
    throw new ResponsePolicyUnavailableException();
  }
}
