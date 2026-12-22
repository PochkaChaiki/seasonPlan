package com.seasonplan.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.domain.PollenIntent;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.pollen.domain.ReservationReceipt;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PollenReservationDecimalTest {
  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void amendmentJsonPreservesOneMilligramInsteadOfCoercingToWholeGrams() throws Exception {
    var command =
        mapper.readValue(
            """
            {"operationId":"%s","planId":"%s","reservationId":"%s",
             "requestedAmount":0.001,"reason":"exact demand"}
            """
                .formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
            Amend.class);
    assertThat(mapper.valueToTree(command).get("requestedAmount").decimalValue())
        .isEqualByComparingTo("0.001");
  }

  @Test
  void journalPayloadPreservesFractionalRequest() throws Exception {
    var payload =
        mapper.readValue(
            """
            {"kind":"REQUEST","planId":"%s","materialRevision":1,"clientKey":"%s",
             "providerKey":"%s","amount":1.001,"actorId":"guardian"}
            """
                .formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
            PollenIntent.Payload.class);
    assertThat(mapper.valueToTree(payload).get("amount").decimalValue())
        .isEqualByComparingTo("1.001");
  }

  @Test
  void exactDecimalAmountsAndWholeGramEvidenceHaveStableNumericIdentity() throws Exception {
    var id = UUID.randomUUID();
    var plan = UUID.randomUUID();
    var reservation = new PollenReservation(id, plan, new BigDecimal("1.0010"));
    reservation.confirm(new BigDecimal("0.001"), "ok", "guardian");
    var receipt = ReservationReceipt.copyOf(reservation);
    assertThat(receipt.requestedAmount()).isEqualByComparingTo("1.001");
    assertThat(receipt.confirmedAmount()).isEqualByComparingTo("0.001");
    assertThat(mapper.readValue(mapper.writeValueAsString(receipt), ReservationReceipt.class))
        .isEqualTo(receipt);
    assertThat(
            reservation.requiresDecision(
                PollenReservationStatus.CONFIRMED, new BigDecimal("0.0010"), "ok", "guardian"))
        .isFalse();
    assertThatThrownBy(() -> reservation.confirm(new BigDecimal("0.002"), "ok", "guardian"))
        .isInstanceOf(DomainValidationException.class);
    var old =
        new ReservationReceipt(
            id, plan, 100, 100, PollenReservationStatus.CONFIRMED, "ok", "guardian");
    var decimal =
        new ReservationReceipt(
            id,
            plan,
            new BigDecimal("100.000"),
            new BigDecimal("100.0"),
            PollenReservationStatus.CONFIRMED,
            "ok",
            "guardian");
    assertThat(decimal).isEqualTo(old);
    assertThat(mapper.readValue(mapper.writeValueAsString(old), ReservationReceipt.class))
        .isEqualTo(decimal);
  }

  @Test
  void rejectsNonpositiveMissingAndSubMilligramAmountsWithoutRounding() {
    for (String amount : new String[] {"0", "-0.001", "0.0001", "1.0001"}) {
      assertThatThrownBy(
              () ->
                  new PollenReservation(
                      UUID.randomUUID(), UUID.randomUUID(), new BigDecimal(amount)))
          .isInstanceOf(DomainValidationException.class);
      var pending = new PollenReservation(UUID.randomUUID(), UUID.randomUUID(), 1);
      assertThatThrownBy(() -> pending.confirm(new BigDecimal(amount), "ok", "guardian"))
          .isInstanceOf(DomainValidationException.class);
    }
    assertThatThrownBy(() -> new PollenReservation(UUID.randomUUID(), UUID.randomUUID(), null))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void loadedWholeGramJournalPayloadAcceptsDecimalReplayButNotChangedAmount() throws Exception {
    var plan = UUID.randomUUID();
    var key = UUID.randomUUID();
    var payload =
        mapper.readValue(
            """
            {"kind":"REQUEST","planId":"%s","materialRevision":1,"clientKey":"%s",
             "providerKey":"%s","amount":100,"actorId":"guardian"}
            """
                .formatted(plan, key, UUID.randomUUID()),
            PollenIntent.Payload.class);
    payload.requireSameInput(
        new PollenIntent.Payload(
            PollenIntent.Kind.REQUEST,
            plan,
            1,
            key,
            UUID.randomUUID(),
            null,
            new BigDecimal("100.000"),
            null,
            "guardian"));
    assertThatThrownBy(
            () ->
                payload.requireSameInput(
                    new PollenIntent.Payload(
                        PollenIntent.Kind.REQUEST,
                        plan,
                        1,
                        key,
                        UUID.randomUUID(),
                        null,
                        new BigDecimal("100.001"),
                        null,
                        "guardian")))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void amendmentJournalCanonicalizesPreviousAndRequestedGramsWithoutLosingPrecision()
      throws Exception {
    var plan = UUID.randomUUID();
    var key = UUID.randomUUID();
    var reservation = UUID.randomUUID();
    for (String grams : new String[] {"100", "100.001"}) {
      var json =
          """
          {"kind":"AMEND","planId":"%s","materialRevision":1,"clientKey":"%s",
           "providerKey":"%s","reservationId":"%s","amount":%s,"actorId":"guardian",
           "comment":"increase","amendment":{"mode":"IN_PLACE_PENDING","previousGrams":99.001,
           "policyVersion":"v1","capabilityVersion":"v1"}}
          """
              .formatted(plan, key, key, reservation, grams);
      var payload = mapper.readValue(json, PollenIntent.Payload.class);
      assertThat(payload.amendment().previousGrams()).isEqualByComparingTo("99.001");
      assertThat(mapper.readValue(mapper.writeValueAsString(payload), PollenIntent.Payload.class))
          .isEqualTo(payload);
      var receipt =
          new ReservationReceipt(
              reservation,
              plan,
              new BigDecimal(grams).setScale(3),
              null,
              PollenReservationStatus.PENDING,
              null,
              null);
      var intent =
          new PollenIntent(
              UUID.randomUUID(),
              payload,
              PollenIntent.State.DISPATCHED,
              null,
              null,
              java.time.Instant.EPOCH);
      assertThat(
              intent
                  .received(receipt)
                  .received(
                      mapper.readValue(
                          mapper.writeValueAsString(receipt), ReservationReceipt.class))
                  .receipt())
          .isEqualTo(receipt);
    }
  }

  @Test
  void rejectedTerminalReplayCannotIntroduceAnAmount() {
    var reservation = new PollenReservation(UUID.randomUUID(), UUID.randomUUID(), 1);
    reservation.reject("no capacity", "guardian");
    assertThatThrownBy(
            () ->
                reservation.requiresDecision(
                    PollenReservationStatus.REJECTED, BigDecimal.ONE, "no capacity", "guardian"))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void usageMustNotRoundAuthoritativeConfirmedReservationEvidence() {
    assertThatThrownBy(
            () ->
                new PollenUsage(UUID.randomUUID(), new BigDecimal("1.0001"), BigDecimal.ZERO, "v1"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
