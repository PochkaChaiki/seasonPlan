package com.seasonplan.reporting.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.reporting.adapter.out.serialization.SeasonReportJson;
import com.seasonplan.reporting.api.ReportHistoryQueries.Entry;
import com.seasonplan.reporting.application.port.ReportHistoryRepository;
import com.seasonplan.reporting.application.port.SeasonReportRepository;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.QueryPage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the season report repository contract. */
@Repository
public class JdbcSeasonReportRepository implements SeasonReportRepository, ReportHistoryRepository {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  /** Creates a JDBC season report repository from the supplied JDBC and mapper. */
  public JdbcSeasonReportRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper.copy().registerModule(new SeasonReportJson());
  }

  /** Returns the latest draft. */
  public Optional<SeasonReport> latestDraft(UUID plan) {
    return latest(plan, "DRAFT");
  }

  /** Returns the latest approved. */
  public Optional<SeasonReport> latestApproved(UUID plan) {
    return latest(plan, "APPROVED");
  }

  private Optional<SeasonReport> latest(UUID plan, String status) {
    return jdbc
        .query(
            "select payload::text from season_report_versions where "
                + "season_plan_id=? and status=? order by version desc limit 1",
            (r, n) -> decode(r.getString(1)),
            plan,
            status)
        .stream()
        .findFirst();
  }

  /** Returns the history for season report. */
  public List<SeasonReport> history(UUID plan) {
    return List.copyOf(
        jdbc.query(
            "select payload::text from season_report_versions where "
                + "season_plan_id=? order by version,status",
            (r, n) -> decode(r.getString(1)),
            plan));
  }

  @Override
  public QueryPage<Entry> historyPage(UUID plan, QueryPage.Request page) {
    return new JdbcPage(
            "select id, version, title, status from "
                + "season_report_versions where season_plan_id = ?",
            plan)
        .read(
            jdbc,
            (rs, row) ->
                new Entry(
                    rs.getObject("id", UUID.class),
                    rs.getInt("version"),
                    rs.getString("title"),
                    SeasonReport.Status.valueOf(rs.getString("status"))),
            "version desc, status desc",
            page);
  }

  /** Returns the next the version. */
  public int nextVersion(UUID plan) {
    return jdbc.queryForObject(
        "select coalesce(max(version),0)+1 from season_report_versions where season_plan_id=?",
        Integer.class,
        plan);
  }

  /** Saves the draft. */
  public void saveDraft(SeasonReport r) {
    if (r.status() != SeasonReport.Status.DRAFT) {
      throw new IllegalArgumentException("draft required");
    }
    insert(r);
  }

  /** Appends the approved. */
  public void appendApproved(SeasonReport r) {
    if (r.status() != SeasonReport.Status.APPROVED) {
      throw new IllegalArgumentException("approved required");
    }
    insert(r);
  }

  private void insert(SeasonReport r) {
    jdbc.update(
        "insert into "
            + "season_report_versions(id,season_plan_id,version,title,"
            + "status,season_type,payload) values(?,?,?,?,?,?,?::jsonb)",
        r.id(),
        r.seasonPlanId(),
        r.version(),
        r.title(),
        r.status().name(),
        r.snapshot().seasonType(),
        encode(r));
  }

  /** Returns the approved for season type. */
  public List<SeasonReport> approvedForSeasonType(String type) {
    return List.copyOf(
        jdbc.query(
            "select r.payload::text from season_report_versions r join "
                + "season_plans s on s.id=r.season_plan_id where "
                + "r.status='APPROVED' and r.season_type=? and "
                + "s.status='ARCHIVED' order by r.season_plan_id,r.version",
            (r, n) -> decode(r.getString(1)),
            type));
  }

  private String encode(SeasonReport r) {
    try {
      return mapper.writeValueAsString(r);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("report serialization failed", e);
    }
  }

  private SeasonReport decode(String s) {
    try {
      return mapper.readValue(s, SeasonReport.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("invalid stored report", e);
    }
  }
}
