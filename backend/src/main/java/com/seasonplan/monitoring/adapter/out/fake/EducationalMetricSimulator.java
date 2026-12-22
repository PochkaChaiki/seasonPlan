package com.seasonplan.monitoring.adapter.out.fake;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.api.MetricIngestion.Observation;
import com.seasonplan.monitoring.application.port.MetricSourceClient;
import com.seasonplan.monitoring.application.port.MetricSourcePolicy;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Local, opt-in educational source. A cursor names the next deterministic observation. */
public final class EducationalMetricSimulator implements MetricSourceClient, MetricSourcePolicy {
  public static final String SOURCE = "educational-metric-simulator";
  private static final String VERSION = "educational-metric-simulator-v1";
  private static final CurrentActor ACTOR =
      new CurrentActor(
          UUID.nameUUIDFromBytes(VERSION.getBytes(StandardCharsets.UTF_8)),
          SOURCE,
          Set.of(ActorRole.CLIMATE_BALANCER));
  private final UUID planId;
  private final String territory;
  private final int pollSeconds;
  private final SeasonQueries seasons;
  private final Clock clock;

  /** Initializes the educational metric simulator and validates its inputs. */
  public EducationalMetricSimulator(
      UUID planId, String territory, int pollSeconds, SeasonQueries seasons, Clock clock) {
    this.planId = java.util.Objects.requireNonNull(planId);
    if (territory == null || territory.isBlank() || pollSeconds < 60 || pollSeconds > 300) {
      throw new IllegalArgumentException(
          "simulator territory and poll interval (60..300 seconds) required");
    }
    this.territory = territory;
    this.pollSeconds = pollSeconds;
    this.seasons = java.util.Objects.requireNonNull(seasons);
    this.clock = java.util.Objects.requireNonNull(clock);
  }

  /** Returns the version identifier for metric simulator. */
  public String version() {
    return VERSION;
  }

  /** Authorizes the metric simulator. */
  public CurrentActor authorize(UUID plan, String source) {
    if (!planId.equals(plan) || !SOURCE.equals(source)) {
      throw new IllegalArgumentException("unmapped simulator source");
    }
    var facts = seasons.get(plan);
    if (facts.status() != SeasonPlanStatus.ACTIVE
        || !facts.targetTerritories().contains(territory)) {
      throw new IllegalStateException("simulator plan is not eligible");
    }
    return ACTOR;
  }

  /** Fetches the metric simulator. */
  public Page fetch(UUID plan, String source, String cursor, int limit) {
    authorize(plan, source);
    if (limit < 1 || limit > 500 || cursor == null) {
      throw new IllegalArgumentException("invalid simulator request");
    }
    if (cursor.isEmpty()) {
      return page(plan, clock.instant().truncatedTo(ChronoUnit.MINUTES).toString(), List.of());
    }
    Instant observedAt = Instant.parse(cursor);
    if (!observedAt.toString().equals(cursor) || observedAt.isAfter(clock.instant())) {
      throw new IllegalArgumentException("invalid simulator cursor");
    }
    var observation =
        new Observation(
            territory,
            SOURCE,
            plan + ":" + cursor,
            VERSION,
            "temperature",
            "CELSIUS",
            BigDecimal.valueOf(20),
            observedAt);
    return page(plan, observedAt.plusSeconds(pollSeconds).toString(), List.of(observation));
  }

  private Page page(UUID plan, String nextCursor, List<Observation> observations) {
    return new Page("metrics-v1-proposed", SOURCE, VERSION, plan, nextCursor, observations);
  }
}
