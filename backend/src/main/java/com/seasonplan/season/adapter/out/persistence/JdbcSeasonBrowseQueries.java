package com.seasonplan.season.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.season.domain.MaterialRevision;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.application.QueryPage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

@Repository
public class JdbcSeasonBrowseQueries implements SeasonBrowseQueries {
    private static final String SUMMARY = """
            select id, season_type, status, created_by, updated_by, created_at, updated_at, material_revision
              from season_plans s
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcSeasonBrowseQueries(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override public Summary getSummary(UUID id) {
        return jdbc.query(SUMMARY + " where id = ?", this::summary, id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("season plan not found: " + id));
    }

    @Override public QueryPage<Summary> search(Filter filter, QueryPage.Request page) {
        var query = new JdbcPage(SUMMARY + " where true");
        query.filter("status = ?", filter.status() == null ? null : filter.status().name());
        query.filter("exists (select 1 from season_plan_target_territories t where t.season_plan_id = s.id and t.territory = ?)", filter.territory());
        // The user is a persisted actor ID, not a request principal or a role.
        query.filter("(created_by = ? or updated_by = ?)", filter.user(), filter.user());
        if (filter.q() != null) {
            var id = canonicalUuid(filter.q());
            if (id != null) query.filter("id = ?", id);
            else query.filter("lower(season_type) like lower(?) escape '!'", literalPrefix(filter.q()));
        }
        return query.read(jdbc, this::summary, "updated_at desc, id desc", page);
    }

    @Override public QueryPage<MaterialRevision> materialHistory(UUID id, CurrentActor actor, QueryPage.Request page) {
        LifecycleAccessPolicy.requireReviewHistory(actor, getSummary(id).createdBy());
        return new JdbcPage("select snapshot from season_plan_material_revisions where season_plan_id = ?", id)
                .read(jdbc, (row, index) -> readRevision(row.getString(1)), "material_revision", page);
    }

    private Summary summary(ResultSet rs, int index) throws SQLException {
        return new Summary(rs.getObject("id", UUID.class), rs.getString("season_type"),
                SeasonPlanStatus.valueOf(rs.getString("status")), rs.getString("created_by"), rs.getString("updated_by"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(), rs.getLong("material_revision"));
    }

    private MaterialRevision readRevision(String json) {
        try { return mapper.readValue(json, MaterialRevision.class); }
        catch (JsonProcessingException error) { throw new IllegalStateException("invalid material revision snapshot", error); }
    }

    private static UUID canonicalUuid(String value) {
        try {
            UUID id = UUID.fromString(value);
            return id.toString().equalsIgnoreCase(value) ? id : null;
        } catch (IllegalArgumentException invalid) { return null; }
    }

    private static String literalPrefix(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
