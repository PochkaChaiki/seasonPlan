package com.seasonplan.reporting.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;
import java.util.*;

public interface SeasonReporting {
  enum Format {
    HTML,
    PDF
  }

  record Export(String filename, String contentType, byte[] content) {
    public Export {
      content = content.clone();
    }

    @Override
    public byte[] content() {
      return content.clone();
    }
  }

  record Presentation(UUID sourceReportId, String title) {}

  SeasonReport generate(UUID plan, String title, CurrentActor actor);

  SeasonReport present(UUID plan, Presentation command, CurrentActor actor);

  SeasonReport approve(UUID plan, UUID report, CurrentActor actor);

  SeasonFacts archive(UUID plan, CurrentActor actor);

  List<SeasonReport> history(UUID plan, CurrentActor actor);

  SeasonReport version(UUID plan, int version, CurrentActor actor);

  List<SeasonReport> comparison(UUID plan, CurrentActor actor);

  SeasonReport.Kpis kpis(UUID plan, int version, CurrentActor actor);

  Export export(UUID plan, int version, Format format, CurrentActor actor);
}
