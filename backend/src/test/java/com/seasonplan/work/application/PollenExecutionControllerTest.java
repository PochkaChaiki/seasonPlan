package com.seasonplan.work.application;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.workflows.adapter.in.web.PollenExecutionController;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PollenExecutionControllerTest {
  @Test
  void consumptionUsesTrustedActorAndOriginalEventIdentity() throws Exception {
    var pollen = mock(PollenOperations.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "keeper", Set.of(ActorRole.POLLEN_GUARDIAN));
    when(actors.currentActor()).thenReturn(actor);
    UUID plan = UUID.randomUUID();
    UUID event = UUID.randomUUID();
    var usage =
        new PollenUsage(
            UUID.randomUUID(), new BigDecimal("100"), new BigDecimal("5"), "provider-v1");
    when(pollen.recordConsumption(
            plan, event, new BigDecimal("5"), ActorRole.POLLEN_GUARDIAN, actor.userId().toString()))
        .thenReturn(usage);
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new PollenExecutionController(
                    pollen,
                    actors,
                    mock(com.seasonplan.workflows.adapter.in.web.PlanReadAccess.class)))
            .build();
    mvc.perform(
            post("/season-plans/{id}/pollen-consumption", plan)
                .contentType("application/json")
                .content("{\"eventId\":\"" + event + "\",\"grams\":5,\"actorId\":\"forged\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("sourceVersion").value("provider-v1"));
    verify(pollen)
        .recordConsumption(
            plan, event, new BigDecimal("5"), ActorRole.POLLEN_GUARDIAN, actor.userId().toString());
  }

  @Test
  void usageAndReconciliationDelegateWithoutProviderAccess() throws Exception {
    var pollen = mock(PollenOperations.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "keeper", Set.of(ActorRole.POLLEN_GUARDIAN));
    when(actors.currentActor()).thenReturn(actor);
    UUID reservation = UUID.randomUUID();
    UUID operation = UUID.randomUUID();
    var usage = new PollenUsage(reservation, BigDecimal.TEN, BigDecimal.ONE, "receipt-v1");
    when(pollen.usage(reservation)).thenReturn(Optional.of(usage));
    when(pollen.reconcileConsumption(
            operation, ActorRole.POLLEN_GUARDIAN, actor.userId().toString()))
        .thenReturn(usage);
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new PollenExecutionController(
                    pollen,
                    actors,
                    mock(com.seasonplan.workflows.adapter.in.web.PlanReadAccess.class)))
            .build();
    mvc.perform(get("/season-plans/{id}/pollen-usage", reservation)).andExpect(status().isOk());
    mvc.perform(post("/pollen-consumption-operations/{id}/reconcile", operation))
        .andExpect(status().isOk());
    verify(pollen)
        .reconcileConsumption(operation, ActorRole.POLLEN_GUARDIAN, actor.userId().toString());
  }
}
