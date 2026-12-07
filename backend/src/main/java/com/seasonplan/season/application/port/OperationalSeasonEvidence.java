package com.seasonplan.season.application.port;

import com.seasonplan.season.api.OperationalSeasonControl.*;
import java.util.UUID;

/** A workflow adapter obtains current detached owner facts under the season command lock. */
@FunctionalInterface
public interface OperationalSeasonEvidence {
    Evidence inspect(UUID planId, Kind kind);
}
