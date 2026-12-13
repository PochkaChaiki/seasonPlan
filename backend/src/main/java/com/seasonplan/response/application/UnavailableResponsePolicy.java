package com.seasonplan.response.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.response.api.*;
import com.seasonplan.response.application.port.ResponseOperationPolicy;
import com.seasonplan.response.domain.*;
import com.seasonplan.season.api.SeasonFacts;
import java.util.*;

public final class UnavailableResponsePolicy implements ResponseOperationPolicy {
  public void requireAvailable() {
    throw new ResponsePolicyUnavailableException();
  }

  public Decision evaluate(
      ResponseCommands.Command command,
      SeasonFacts plan,
      List<MagicIncident> incidents,
      List<CorrectionAction> corrections,
      CurrentActor actor) {
    throw new ResponsePolicyUnavailableException();
  }
}
