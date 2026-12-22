package com.seasonplan.shared.adapter.out.persistence;

import com.seasonplan.shared.application.QueryPage;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/** Appended clauses are fixed SQL from the owner; filter values are always bound. */
public final class JdbcPage {
  private final StringBuilder statement;
  private final List<Object> parameters;

  /** Creates a JDBC page from the supplied SQL and arguments. */
  public JdbcPage(String sql, Object... arguments) {
    statement = new StringBuilder(sql);
    parameters = new ArrayList<>(List.of(arguments));
  }

  /** Adds a parameterized filter when its input is present. */
  public void filter(String clause, Object value, Object... otherValues) {
    if (value != null) {
      statement.append(" and ").append(clause);
      parameters.add(value);
      parameters.addAll(List.of(otherValues));
    }
  }

  /** Reads the page matching the supplied criteria. */
  public <T> QueryPage<T> read(
      JdbcTemplate jdbc, RowMapper<T> mapper, String orderBy, QueryPage.Request page) {
    List<T> rows = rows(jdbc, mapper, orderBy, page.limit() + 1, page.offset());
    return new QueryPage<>(
        rows.subList(0, Math.min(rows.size(), page.limit())), rows.size() > page.limit());
  }

  /** Returns the rows. */
  public <T> List<T> rows(
      JdbcTemplate jdbc, RowMapper<T> mapper, String orderBy, int limit, int offset) {
    var args = new ArrayList<>(parameters);
    args.add(limit);
    args.add(offset);
    return jdbc.query(
        statement + " order by " + orderBy + " limit ? offset ?", mapper, args.toArray());
  }
}
