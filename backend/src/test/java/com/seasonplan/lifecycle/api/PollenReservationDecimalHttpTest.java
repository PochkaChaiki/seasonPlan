package com.seasonplan.lifecycle.api;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.pollen.api.PollenResources;
import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.workflows.adapter.in.web.LifecycleController;
import com.seasonplan.workflows.adapter.in.web.PlanReadAccess;
import com.seasonplan.workflows.adapter.in.web.PollenResourceController;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PollenReservationDecimalHttpTest {
  @ParameterizedTest
  @ValueSource(strings = {"0.001", "1.001", "1"})
  void requestConfirmationAndAmendmentTransportExactGramsAndWholeGramInput(String grams)
      throws Exception {
    var pollen = mock(PollenOperations.class);
    var resources = mock(PollenResources.class);
    var actor = new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.POLLEN_GUARDIAN));
    CurrentActorProvider actors = () -> actor;
    var access = mock(PlanReadAccess.class);
    var plan = UUID.randomUUID();
    var key = UUID.randomUUID();
    var id = UUID.randomUUID();
    var amount = new BigDecimal(grams);
    var pending =
        new ReservationFacts(
            id, plan, amount, null, PollenReservationStatus.PENDING, null, null, 1L, false);
    var confirmed =
        new ReservationFacts(
            id,
            plan,
            amount,
            amount,
            PollenReservationStatus.CONFIRMED,
            "ok",
            actor.userId().toString(),
            1L,
            false);
    when(pollen.requestReservation(
            plan, key, amount, ActorRole.POLLEN_GUARDIAN, actor.userId().toString()))
        .thenReturn(pending);
    when(pollen.confirmReservation(
            id, amount, "ok", ActorRole.POLLEN_GUARDIAN, actor.userId().toString()))
        .thenReturn(confirmed);
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new LifecycleController(null, pollen, null, actors, access, null),
                new PollenResourceController(resources, actors, access))
            .build();
    mvc.perform(
            post("/season-plans/{id}/pollen-reservations", plan)
                .contentType("application/json")
                .content("{\"requestId\":\"" + key + "\",\"requestedAmount\":" + grams + "}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requestedAmount").value(amount.doubleValue()));
    mvc.perform(
            post("/pollen-reservations/{id}/confirm", id)
                .contentType("application/json")
                .content("{\"confirmedAmount\":" + grams + ",\"comment\":\"ok\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.confirmedAmount").value(amount.doubleValue()));
    mvc.perform(
            post("/season-plans/{id}/pollen-reservations/{reservationId}/amend", plan, id)
                .contentType("application/json")
                .content(
                    "{\"operationId\":\""
                        + key
                        + "\",\"requestedAmount\":"
                        + grams
                        + ",\"reason\":\"increase\"}"))
        .andExpect(status().isOk());
    verify(resources).amend(new PollenResources.Amend(key, plan, id, amount, "increase"), actor);
    verify(pollen)
        .requestReservation(
            plan, key, amount, ActorRole.POLLEN_GUARDIAN, actor.userId().toString());
    verify(pollen)
        .confirmReservation(id, amount, "ok", ActorRole.POLLEN_GUARDIAN, actor.userId().toString());
  }
}
