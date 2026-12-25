package com.seasonplan.season.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.season.api.PlanVisibility;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.season.domain.MaterialRevision;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.application.QueryPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the season browse queries contract. */
@Repository
public class JdbcSeasonBrowseQueries implements SeasonBrowseQueries {
  private static final String SUMMARY =
      """
      select id, season_type, status, created_by, updated_by, created_at, updated_at, material_revision
        from season_plans s
      """;

  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  /** Creates JDBC season browse queries from the supplied JDBC and mapper. */
  public JdbcSeasonBrowseQueries(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  @Override
  public Summary getSummary(UUID id) {
    return jdbc.query(SUMMARY + " where id = ? and deleted_at is null", this::summary, id).stream()
        .findFirst()
        .orElseThrow(() -> new NotFoundException("season plan not found: " + id));
  }

  @Override
  public QueryPage<Summary> search(Filter filter, CurrentActor actor, QueryPage.Request page) {
    var query = new JdbcPage(SUMMARY + " where deleted_at is null");
    var visibility = PlanVisibility.forActor(actor);
    visibility.requireDiscovery();
    if (!visibility.all()) {
      var clauses = new ArrayList<String>();
      var parameters = new ArrayList<Object>();
      if (visibility.creator() != null) {
        clauses.add("created_by = ?");
        parameters.add(visibility.creator());
      }
      if (!visibility.statuses().isEmpty()) {
        clauses.add(
            "status in ("
                + String.join(", ", Collections.nCopies(visibility.statuses().size(), "?"))
                + ")");
        visibility.statuses().forEach(status -> parameters.add(status.name()));
      }
      query.filter(
          "(" + String.join(" or ", clauses) + ")",
          parameters.get(0),
          parameters.subList(1, parameters.size()).toArray());
    }
    query.filter("status = ?", filter.status() == null ? null : filter.status().name());
    query.filter(
        "exists (select 1 from season_plan_target_territories t where "
            + "t.season_plan_id = s.id and lower(trim(t.territory)) = "
            + "lower(?))",
        filter.territory());
    query.filter("created_by = ?", filter.user());
    if (filter.q() != null) {
      var term = literalContains(filter.q());
      query.filter(
          "(s.id::text like lower(?) escape '!' or lower(season_type) "
              + "like lower(?) escape '!' or exists (select 1 from "
              + "season_plan_target_territories t where t.season_plan_id = "
              + "s.id and lower(t.territory) like lower(?) escape '!'))",
          term,
          term,
          term);
    }
    return query.read(jdbc, this::summary, "created_at desc, id desc", page);
  }

  @Override
  public QueryPage<MaterialRevision> materialHistory(
      UUID id, CurrentActor actor, QueryPage.Request page) {
    var creator =
        jdbc
            .queryForList("select created_by from season_plans where id = ?", String.class, id)
            .stream()
            .findFirst()
            .orElseThrow(() -> new NotFoundException("season plan not found: " + id));
    LifecycleAccessPolicy.requireReviewHistory(actor, creator);
    return new JdbcPage(
            "select snapshot from season_plan_material_revisions where season_plan_id = ?", id)
        .read(jdbc, (row, index) -> readRevision(row.getString(1)), "material_revision", page);
  }

  private Summary summary(ResultSet rs, int index) throws SQLException {
    return new Summary(
        rs.getObject("id", UUID.class),
        rs.getString("season_type"),
        SeasonPlanStatus.valueOf(rs.getString("status")),
        rs.getString("created_by"),
        rs.getString("updated_by"),
        rs.getTimestamp("created_at").toInstant(),
        rs.getTimestamp("updated_at").toInstant(),
        rs.getLong("material_revision"));
  }

  private MaterialRevision readRevision(String json) {
    try {
      return mapper.readValue(json, MaterialRevision.class);
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("invalid material revision snapshot", error);
    }
  }

  private static String literalContains(String value) {
    return "%" + value.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
  }
}
