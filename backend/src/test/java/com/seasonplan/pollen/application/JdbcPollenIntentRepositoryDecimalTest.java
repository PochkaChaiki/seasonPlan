package com.seasonplan.pollen.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.pollen.adapter.out.persistence.JdbcPollenIntentRepository;
import com.seasonplan.pollen.domain.PollenIntent;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.pollen.domain.ReservationReceipt;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcPollenIntentRepositoryDecimalTest {
  @ParameterizedTest
  @ValueSource(strings = {"100", "0.001", "100.001"})
  void storedWholeAndFractionalJournalEvidenceReplaysAndWritesWithoutLoss(String grams)
      throws Exception {
    var jdbc = mock(JdbcTemplate.class);
    var mapper = new ObjectMapper();
    var repository = new JdbcPollenIntentRepository(jdbc, mapper);
    var id = UUID.randomUUID();
    var plan = UUID.randomUUID();
    var key = UUID.randomUUID();
    var reservation = UUID.randomUUID();
    var rs = mock(ResultSet.class);
    when(rs.getObject("id", UUID.class)).thenReturn(id);
    when(rs.getString("payload"))
        .thenReturn(
            """
            {"kind":"REQUEST","planId":"%s","materialRevision":1,"clientKey":"%s",
             "providerKey":"%s","amount":%s,"actorId":"guardian"}
            """
                .formatted(plan, key, key, grams));
    when(rs.getString("state")).thenReturn("APPLIED");
    when(rs.getString("receipt"))
        .thenReturn(
            """
            {"id":"%s","seasonPlanId":"%s","requestedAmount":%s,"confirmedAmount":%s,
             "status":"CONFIRMED","comment":"ok","confirmedBy":"guardian"}
            """
                .formatted(reservation, plan, grams, grams));
    when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(Instant.EPOCH));
    when(jdbc.query(
            anyString(), org.mockito.ArgumentMatchers.<RowMapper<PollenIntent>>any(), eq(id)))
        .thenAnswer(
            call -> {
              RowMapper<PollenIntent> row = call.getArgument(1);
              return List.of(row.mapRow(rs, 0));
            });
    var stored = repository.find(id).orElseThrow();
    var amount = new BigDecimal(grams).setScale(3);
    stored
        .payload()
        .requireSameInput(
            new PollenIntent.Payload(
                PollenIntent.Kind.REQUEST, plan, 1, key, key, null, amount, null, "guardian"));
    assertThat(
            stored.received(
                new ReservationReceipt(
                    reservation,
                    plan,
                    amount,
                    amount,
                    PollenReservationStatus.CONFIRMED,
                    "ok",
                    "guardian")))
        .isSameAs(stored);
    assertThat(stored.receipt().requestedAmount()).isEqualByComparingTo(grams);
    repository.insert(
        new PollenIntent(
            id, stored.payload(), PollenIntent.State.DISPATCHED, null, null, Instant.EPOCH));
    var insertion =
        mockingDetails(jdbc).getInvocations().stream()
            .filter(call -> call.getMethod().getName().equals("update"))
            .findFirst()
            .orElseThrow();
    var payloadJson = mapper.readTree((String) insertion.getArguments()[4]);
    assertThat(payloadJson.path("amount").decimalValue()).isEqualByComparingTo(grams);
  }
}
