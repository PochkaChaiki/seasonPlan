package com.seasonplan.season.adapter.out.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import com.seasonplan.season.application.port.OperationalSeasonReceipts;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** PostgreSQL implementation of the operational season receipts contract. */
public final class JdbcOperationalSeasonReceipts implements OperationalSeasonReceipts {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  /** Creates JDBC operational season receipts from the supplied JDBC and mapper. */
  public JdbcOperationalSeasonReceipts(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  /** Finds the receipt by operation ID. */
  public Optional<Receipt> find(UUID operationId) {
    return jdbc
        .query(
            "select evidence from season_operational_receipts where operation_id = ?",
            (rs, row) -> read(rs.getString(1)),
            operationId)
        .stream()
        .findFirst();
  }

  private Receipt read(String json) {
    try {
      return mapper.readValue(json, Receipt.class);
    } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
      throw new IllegalStateException("Invalid operational evidence", invalid);
    }
  }

  /** Inserts the operational season receipts. */
  public void insert(Receipt value) {
    jdbc.update(
        """
        insert into season_operational_receipts(operation_id, season_plan_id, material_revision, kind, actor_id,
            recorded_at, resulting_version, result_status, stabilization_id, evidence)
        values (?, ?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb))
        """,
        value.command().operationId(),
        value.command().planId(),
        value.materialRevision(),
        value.command().kind().name(),
        value.actorId(),
        Timestamp.from(value.recordedAt()),
        value.resultingVersion(),
        value.after().name(),
        value.command().stabilizationId(),
        com.seasonplan.shared.adapter.out.persistence.JdbcJson.write(mapper, value));
  }
}
