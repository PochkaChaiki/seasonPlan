package com.seasonplan.season.application.port;

import com.seasonplan.season.api.OperationalSeasonControl.Evidence;
import com.seasonplan.season.api.OperationalSeasonControl.Kind;
import java.util.UUID;

/** A workflow adapter obtains current detached owner facts under the season command lock. */
@FunctionalInterface
public interface OperationalSeasonEvidence {
  /** Inspects the supplied facts for operational season evidence. */
  Evidence inspect(UUID planId, Kind kind);
}
