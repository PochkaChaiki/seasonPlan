package com.seasonplan.reference;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.seasonplan.reference.api.*;
import com.seasonplan.workflows.adapter.in.web.ReferenceController;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ReferenceControllerTest {
  @Test
  void catalogAndPersistedProvenanceHaveAdditiveReadRoutes() throws Exception {
    var data = mock(ReferenceData.class);
    when(data.metrics()).thenReturn(List.of(MetricDefinition.values()));
    UUID id = UUID.randomUUID();
    when(data.evidence(id)).thenReturn(Optional.empty());
    var mvc = MockMvcBuilders.standaloneSetup(new ReferenceController(data)).build();
    mvc.perform(get("/reference/metrics"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].key").value("temperature"))
        .andExpect(jsonPath("$[0].unit").value("CELSIUS"));
    mvc.perform(get("/reference/calendar-evidence/" + id)).andExpect(status().isNotFound());
  }

  @Test
  void absentCalendarPolicyReturnsStableUnavailable() throws Exception {
    var data = mock(ReferenceData.class);
    when(data.evaluate(any())).thenThrow(new ReferenceUnavailableException("calendar-freshness"));
    var mvc =
        MockMvcBuilders.standaloneSetup(new ReferenceController(data))
            .setControllerAdvice(
                new com.seasonplan.workflows.adapter.in.web.LifecycleExceptionHandler())
            .build();
    mvc.perform(
            post("/reference/calendar-validations")
                .contentType("application/json")
                .content("{\"seasonType\":\"SPRING\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("REFERENCE_UNAVAILABLE"));
  }
}
