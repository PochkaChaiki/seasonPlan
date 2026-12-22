package com.seasonplan.reporting.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;
import java.util.List;
import java.util.UUID;

/** Capability boundary for season reporting. */
public interface SeasonReporting {
  /** Supported values for format. */
  enum Format {
    HTML,
    PDF
  }

  /** Export for season reporting. */
  record Export(String filename, String contentType, byte[] content) {
    public Export {
      content = content.clone();
    }

    @Override
    public byte[] content() {
      return content.clone();
    }
  }

  /** Presentation for season reporting. */
  record Presentation(UUID sourceReportId, String title) {}

  /** Generates the season report. */
  SeasonReport generate(UUID plan, String title, CurrentActor actor);

  /** Returns the present. */
  SeasonReport present(UUID plan, Presentation command, CurrentActor actor);

  /** Approves the season reporting. */
  SeasonReport approve(UUID plan, UUID report, CurrentActor actor);

  /** Archives the season reporting. */
  SeasonFacts archive(UUID plan, CurrentActor actor);

  /** Returns the history for season reporting. */
  List<SeasonReport> history(UUID plan, CurrentActor actor);

  /** Returns the version identifier for season reporting. */
  SeasonReport version(UUID plan, int version, CurrentActor actor);

  /** Returns the comparison for season reporting. */
  List<SeasonReport> comparison(UUID plan, CurrentActor actor);

  /** Returns the KPIs. */
  SeasonReport.Kpis kpis(UUID plan, int version, CurrentActor actor);

  /** Exports the season reporting in the requested format. */
  Export export(UUID plan, int version, Format format, CurrentActor actor);
}
