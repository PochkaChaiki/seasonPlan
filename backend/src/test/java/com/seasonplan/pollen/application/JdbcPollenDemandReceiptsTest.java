package com.seasonplan.pollen.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.seasonplan.pollen.adapter.out.persistence.JdbcPollenDemandReceipts;
import com.seasonplan.pollen.api.PollenResources.Calculate;
import com.seasonplan.pollen.api.PollenResources.Calculation;
import com.seasonplan.pollen.api.PollenResources.DemandInput;
import com.seasonplan.pollen.api.PollenResources.Estimate;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcPollenDemandReceiptsTest {
  @Test
  void receiptJsonWritesAndReadsExactDecimalEvidence() throws Exception {
    var jdbc = mock(JdbcTemplate.class);
    var mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    var repository = new JdbcPollenDemandReceipts(jdbc, mapper);
    var id = UUID.randomUUID();
    var plan =
        new SeasonFacts(
            id,
            "SPRING",
            List.of("a"),
            List.of(),
            Map.of(),
            Map.of(),
            SeasonPlanStatus.SUBMITTED,
            null,
            List.of(),
            "a",
            "a",
            Instant.EPOCH,
            Instant.EPOCH,
            List.of(),
            null,
            1,
            UUID.randomUUID(),
            null);
    var receipt =
        new Calculation(
            new Calculate(UUID.randomUUID(), id, 1),
            new DemandInput(plan, List.of()),
            new Estimate(new BigDecimal("12.345"), "v1"),
            UUID.randomUUID(),
            Instant.EPOCH);
    repository.insert(receipt);
    var invocation =
        mockingDetails(jdbc).getInvocations().stream()
            .filter(i -> i.getMethod().getName().equals("update"))
            .findFirst()
            .orElseThrow();
    Object[] args = invocation.getArguments();
    String json = (String) args[6];
    assertThat(json).contains("12.345");
    var rs = mock(ResultSet.class);
    when(rs.getString(1)).thenReturn(json);
    when(jdbc.query(anyString(), any(RowMapper.class), any(Object.class)))
        .thenAnswer(
            call -> {
              RowMapper<Calculation> row = call.getArgument(1);
              return List.of(row.mapRow(rs, 0));
            });
    assertThat(repository.find(receipt.command().operationId())).contains(receipt);
  }
}
