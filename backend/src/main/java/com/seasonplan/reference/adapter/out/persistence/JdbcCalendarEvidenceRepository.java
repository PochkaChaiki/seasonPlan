package com.seasonplan.reference.adapter.out.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.reference.api.ReferenceData.Receipt;
import com.seasonplan.reference.application.port.CalendarEvidenceRepository;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

public final class JdbcCalendarEvidenceRepository implements CalendarEvidenceRepository {
  private final JdbcTemplate jdbc;
  private final ObjectMapper json;

  public JdbcCalendarEvidenceRepository(JdbcTemplate jdbc, ObjectMapper json) {
    this.jdbc = jdbc;
    this.json =
        json.copy()
            .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  }

  public void insert(Receipt value) {
    try {
      jdbc.update(
          "insert into calendar_validation_evidence(id,payload) values (?,?::jsonb)",
          value.id(),
          json.writeValueAsString(value));
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException("calendar evidence serialization failed");
    }
  }

  public java.util.List<com.seasonplan.reference.api.ReferenceData.TerritoryEvidence> territories(
      int limit, int offset) {
    if (limit < 1 || limit > 100 || offset < 0)
      throw new IllegalArgumentException("invalid reference page");
    return jdbc.query(
        "select t.territory,payload->'evidence'->>'ruleVersion',payload->'evidence'->>'snapshotId',payload->'evidence'->>'validUntil',id from calendar_validation_evidence cross join lateral jsonb_array_elements_text(payload->'evidence'->'request'->'targetTerritories') t(territory) order by t.territory,id limit ? offset ?",
        (rs, n) ->
            new com.seasonplan.reference.api.ReferenceData.TerritoryEvidence(
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                java.time.Instant.parse(rs.getString(4)),
                rs.getObject(5, UUID.class)),
        limit,
        offset);
  }

  public Optional<Receipt> find(UUID id) {
    return jdbc
        .query(
            "select payload::text from calendar_validation_evidence where id=?",
            (rs, n) -> {
              try {
                return json.readValue(rs.getString(1), Receipt.class);
              } catch (Exception e) {
                throw new IllegalStateException("stored calendar evidence invalid");
              }
            },
            id)
        .stream()
        .findFirst();
  }
}
