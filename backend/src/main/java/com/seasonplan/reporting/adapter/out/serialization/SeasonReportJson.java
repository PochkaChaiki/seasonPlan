package com.seasonplan.reporting.adapter.out.serialization;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.seasonplan.reporting.domain.SeasonReport;

import java.util.List;

/** Keep absent additive evidence out of legacy HTTP responses and sealed draft JSON. */
public final class SeasonReportJson extends SimpleModule {
    public SeasonReportJson() {
        super("SeasonReportJson");
        setMixInAnnotation(SeasonReport.class, ReportFields.class);
        setMixInAnnotation(SeasonReport.TaskResult.class, TaskFields.class);
        setMixInAnnotation(SeasonReport.Kpis.class, KpiFields.class);
    }

    private interface ReportFields {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        SeasonReport.KpiEvidence kpiEvidence();
    }

    private interface TaskFields {
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<SeasonReport.TaskParticipation> participants();
    }

    private interface KpiFields {
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<SeasonReport.RoleKpi> roleKpis();
    }
}
