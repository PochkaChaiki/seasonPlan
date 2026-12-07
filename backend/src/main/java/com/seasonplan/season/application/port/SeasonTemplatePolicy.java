package com.seasonplan.season.application.port;

import com.seasonplan.season.domain.MaterialParameters;
import java.util.List;
import java.util.UUID;

/** Supplies archive access and similarity/ranking without changing the source plan. */
public interface SeasonTemplatePolicy {
    record Archived(UUID id, String creator, MaterialParameters material) { }
    String version();
    boolean mayCopy(String plannerId, Archived source);
    List<UUID> rank(String plannerId, MaterialParameters proposed, List<Archived> visible);
}
