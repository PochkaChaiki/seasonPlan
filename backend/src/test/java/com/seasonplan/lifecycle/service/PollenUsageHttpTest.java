package com.seasonplan.lifecycle.service;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.pollen.api.PollenTreeUnavailableException;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.season.application.SeasonQueryService;
import com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler;
import com.seasonplan.workflows.adapter.in.web.PlanReadAccess;
import com.seasonplan.workflows.adapter.in.web.PollenExecutionController;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PollenUsageHttpTest {
  @Test
  void planIdentityReachesOwnerAndPendingPlanCannotReadSummary() throws Exception {
    var f = new ExecutionTestFixture(com.seasonplan.season.domain.SeasonPlanStatus.DRAFT);
    UUID reservation = UUID.randomUUID();
    var client = mock(PollenTreeClient.class);
    var service =
        PollenTestServices.create(
            new SeasonQueryService(f.plans),
            client,
            () -> f.outbox,
            f.transactions,
            f.audit,
            f.clock);
    when(client.summary(f.plan.id())).thenReturn(Optional.empty());
    var mvc =
        MockMvcBuilders.standaloneSetup(
                new PollenExecutionController(
                    new com.seasonplan.pollen.application.PollenOperationsFacade(service),
                    mock(CurrentActorProvider.class),
                    mock(PlanReadAccess.class)))
            .setControllerAdvice(new LifecycleExceptionHandler())
            .build();
    mvc.perform(get("/season-plans/{id}/pollen-usage", f.plan.id()))
        .andExpect(status().isNotFound());
    verify(client).summary(f.plan.id());
    verify(client, never()).summary(reservation);
    when(client.requestReservation(eq(f.plan.id()), any(UUID.class), eq(100), eq("guardian")))
        .thenThrow(new PollenTreeUnavailableException("lost"));
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                service.requestReservation(
                    f.plan.id(), UUID.randomUUID(), 100, ActorRole.POLLEN_GUARDIAN, "guardian"))
        .isInstanceOf(PollenTreeUnavailableException.class);
    clearInvocations(client);
    mvc.perform(get("/season-plans/{id}/pollen-usage", f.plan.id()))
        .andExpect(status().isServiceUnavailable());
    verify(client, never()).summary(any());
  }
}
