package com.seasonplan.pollen.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.seasonplan.pollen.api.PollenResources.Calculation;
import com.seasonplan.pollen.application.port.PollenDemandReceipts;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** PostgreSQL implementation of the pollen demand receipts contract. */
public final class JdbcPollenDemandReceipts implements PollenDemandReceipts {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  /** Creates JDBC pollen demand receipts from the supplied JDBC and mapper. */
  public JdbcPollenDemandReceipts(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper.copy().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  @Override
  public Optional<Calculation> find(UUID id) {
    return jdbc
        .query(
            "select evidence from pollen_demand_receipts where operation_id = ?",
            (rs, row) -> {
              try {
                return mapper.readValue(rs.getString(1), Calculation.class);
              } catch (JsonProcessingException invalid) {
                throw new IllegalStateException("Invalid pollen demand evidence", invalid);
              }
            },
            id)
        .stream()
        .findFirst();
  }

  @Override
  public void insert(Calculation value) {
    jdbc.update(
        """
        insert into pollen_demand_receipts(operation_id, season_plan_id, material_revision, actor_id, calculated_at, evidence)
        values (?, ?, ?, ?, ?, cast(? as jsonb))
        """,
        value.command().operationId(),
        value.command().planId(),
        value.command().materialRevision(),
        value.actorId(),
        Timestamp.from(value.calculatedAt()),
        com.seasonplan.shared.adapter.out.persistence.JdbcJson.write(mapper, value));
  }
}
