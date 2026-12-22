package com.seasonplan.monitoring.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seasonplan.monitoring.api.MetricIngestion.Observation;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.application.EducationalCorrectionEscalationPolicy;
import com.seasonplan.response.application.EducationalResponsePolicy;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.SeasonFacts;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EducationalMonitoringPoliciesTest {
  @Test
  void pinnedRulesDriveDecimalBoundariesAndCorrection() {
    var plan = mock(SeasonFacts.class);
    var snapshot = mock(ExecutionRuleSnapshot.class);
    when(plan.executionRules()).thenReturn(snapshot);
    when(plan.targetClimateMetrics()).thenReturn(Map.of("temperature", 20.0));
    when(snapshot.metrics())
        .thenReturn(
            Map.of(
                "temperature",
                new ExecutionRuleSnapshot.MetricSettings(new BigDecimal("2"), "owner", 3600)));
    when(snapshot.version()).thenReturn("pinned-v1");
    when(plan.id()).thenReturn(UUID.randomUUID());
    var policy = new EducationalMetricAssessmentPolicy();
    var now = Instant.parse("2025-01-01T00:00:00Z");
    var normal = policy.evaluate(plan, observation("21.9", now), UUID.randomUUID(), now, null);
    assertFalse(normal.deviating());
    assertEquals(new BigDecimal("0.9500"), normal.score());
    var deviation = policy.evaluate(plan, observation("22", now), UUID.randomUUID(), now, null);
    assertTrue(deviation.deviating());
    assertFalse(deviation.critical());
    assertEquals("owner", deviation.reaction().correction().owner());
    assertEquals(now.plusSeconds(3600), deviation.reaction().correction().deadline());
    assertEquals("pinned-v1", deviation.ruleVersion());
    var critical = policy.evaluate(plan, observation("24", now), UUID.randomUUID(), now, null);
    assertTrue(critical.critical());
    assertEquals(
        MagicIncident.Severity.CRITICAL.name(), critical.reaction().incident().severity().name());
    assertFalse(critical.enterCorrection());
  }

  private Observation observation(String value, Instant at) {
    return new Observation(
        "T", "manual", "event", "v1", "temperature", "CELSIUS", new BigDecimal(value), at);
  }

  @Test
  void responseClassificationUsesConfiguredCatalog() {
    var rules = mock(com.seasonplan.response.application.port.IncidentRuleProvider.class);
    when(rules.severityFor(MagicIncident.Type.CLIMATE)).thenReturn(MagicIncident.Severity.HIGH);
    var command =
        new ResponseCommands.Command(
            UUID.randomUUID(),
            UUID.randomUUID(),
            ResponseCommands.Kind.REGISTER,
            null,
            null,
            MagicIncident.Type.CLIMATE,
            null,
            "cause",
            "effect",
            null,
            null,
            null,
            null,
            null);
    var decision =
        new EducationalResponsePolicy(rules).evaluate(command, null, List.of(), List.of(), null);
    assertEquals(MagicIncident.Severity.HIGH, decision.registrationSeverity());
    assertFalse(decision.version().isBlank());
  }

  @Test
  void escalationWaitsForDeadlineThenRepeatsDaily() {
    var now = Instant.parse("2025-01-01T00:00:00Z");
    var deadline = now.plusSeconds(3600);
    var action =
        CorrectionAction.open(
            UUID.randomUUID(), UUID.randomUUID(), null, "key", "fix", "owner", deadline);
    var policy = new EducationalCorrectionEscalationPolicy();
    var before = policy.evaluate(action, null, now);
    assertTrue(before.recipients().isEmpty());
    assertEquals(deadline.plusSeconds(1), before.nextRun());
    var after = policy.evaluate(action, null, deadline.plusSeconds(1));
    assertTrue(after.recipients().contains("owner"));
    assertEquals(deadline.plusSeconds(86401), after.nextRun());
  }
}
