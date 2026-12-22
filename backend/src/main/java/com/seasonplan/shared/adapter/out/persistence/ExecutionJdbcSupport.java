package com.seasonplan.shared.adapter.out.persistence;

import com.seasonplan.shared.domain.ExecutionTime;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Shared helpers for execution JDBC. */
public final class ExecutionJdbcSupport {
  private ExecutionJdbcSupport() {}

  /** Returns the time. */
  public static Instant time(Instant value) {
    return ExecutionTime.canonical(value);
  }

  /** Returns the timestamp. */
  public static Timestamp timestamp(Instant value) {
    return value == null ? null : Timestamp.from(time(value));
  }

  /** Returns the instant. */
  public static Instant instant(Timestamp value) {
    return value == null ? null : value.toInstant();
  }

  /** Checks the canonical before allowing the operation. */
  public static void requireCanonical(
      JdbcTemplate jdbc, String table, String planColumn, UUID planId) {
    String sql =
        "select exists (select 1 from "
            + table
            + " where canonical is null"
            + (planId == null ? "" : " and " + planColumn + " = ?")
            + ")";
    Boolean exists =
        planId == null
            ? jdbc.queryForObject(sql, Boolean.class)
            : jdbc.queryForObject(sql, Boolean.class, planId);
    if (Boolean.TRUE.equals(exists)) {
      throw new com.seasonplan.shared.application.LegacyExecutionMetadataException(table);
    }
  }

  /** Reports whether the execution JDBC support is same time. */
  public static boolean sameTime(Instant first, Instant second) {
    return Objects.equals(time(first), time(second));
  }
}
