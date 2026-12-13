package com.seasonplan.shared.domain;

/** Named intervals sent to the calendar provider and captured as plan material. */
public record SeasonSchedule(
    TimeWindow seasonPeriod, TimeWindow launchWindow, TimeWindow completionWindow) {}
