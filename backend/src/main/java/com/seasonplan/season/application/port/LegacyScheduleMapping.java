package com.seasonplan.season.application.port;

import com.seasonplan.season.domain.MaterialParameters;
import com.seasonplan.shared.domain.SeasonSchedule;

public interface LegacyScheduleMapping {
    String version();
    SeasonSchedule map(MaterialParameters material);
}
