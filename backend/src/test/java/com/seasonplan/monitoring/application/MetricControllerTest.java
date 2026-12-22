package com.seasonplan.monitoring.application;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.api.MetricPolicyUnavailableException;
import com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler;
import com.seasonplan.workflows.adapter.in.web.MetricController;
import com.seasonplan.workflows.adapter.in.web.OperationalRequestExceptionHandler;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MetricControllerTest {
  @Test
  void invalidOwnerObservationReturnsBadRequestWithoutInternalDetails() throws Exception {
    var ingestion = mock(MetricIngestion.class);
    var actors = mock(CurrentActorProvider.class);
    when(actors.currentActor())
        .thenReturn(
            new CurrentActor(UUID.randomUUID(), "balancer", Set.of(ActorRole.CLIMATE_BALANCER)));
    when(ingestion.record(any(), any(), any()))
        .thenThrow(new IllegalArgumentException("internal validation detail"));
    var mvc =
        MockMvcBuilders.standaloneSetup(new MetricController(ingestion, actors, null))
            .setControllerAdvice(new OperationalRequestExceptionHandler())
            .build();
    mvc.perform(
            post("/season-plans/{id}/measurements", UUID.randomUUID())
                .contentType("application/json")
                .content(
                    "{\"territory\":\"north\",\"source\":\"manual\","
                        + "\"eventId\":\"one\",\"sourceVersion\":\"v1\","
                        + "\"metric\":\"temperature\",\"unit\":\"CELSIUS\",\"value\":1,"
                        + "\"observedAt\":\"2026-01-01T00:00:00Z\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("code").value("INVALID_OPERATIONAL_REQUEST"));
  }

  @Test
  void measurementsUseTrustedActorAndExplicitUnavailable() throws Exception {
    var ingestion = mock(MetricIngestion.class);
    var actors = mock(CurrentActorProvider.class);
    var actor = new CurrentActor(UUID.randomUUID(), "balancer", Set.of(ActorRole.CLIMATE_BALANCER));
    when(actors.currentActor()).thenReturn(actor);
    when(ingestion.record(any(), any(), eq(actor)))
        .thenThrow(new MetricPolicyUnavailableException());
    var mvc =
        MockMvcBuilders.standaloneSetup(new MetricController(ingestion, actors, null))
            .setControllerAdvice(new LifecycleExceptionHandler())
            .build();
    mvc.perform(
            post("/season-plans/{id}/measurements", UUID.randomUUID())
                .contentType("application/json")
                .content(
                    "{\"territory\":\"north\",\"source\":\"manual\","
                        + "\"eventId\":\"one\",\"sourceVersion\":\"v1\","
                        + "\"metric\":\"temperature\",\"unit\":\"CELSIUS\",\"value\":1,"
                        + "\"observedAt\":\"2026-01-01T00:00:00Z\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("code").value("METRIC_POLICY_UNAVAILABLE"));
    verify(ingestion).record(any(), any(), eq(actor));
  }
}
