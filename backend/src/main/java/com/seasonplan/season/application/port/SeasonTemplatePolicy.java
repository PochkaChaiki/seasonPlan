package com.seasonplan.season.application.port;

import com.seasonplan.season.domain.MaterialParameters;
import java.util.List;
import java.util.UUID;

/** Supplies archive access and similarity/ranking without changing the source plan. */
public interface SeasonTemplatePolicy {
  /** Archived for season template policy. */
  record Archived(UUID id, String creator, MaterialParameters material) {}

  /** Returns the version identifier for season template. */
  String version();

  /** Reports whether the season template is may copy. */
  boolean mayCopy(String plannerId, Archived source);

  /** Returns the rank. */
  List<UUID> rank(String plannerId, MaterialParameters proposed, List<Archived> visible);
}
