package com.seasonplan.monitoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.api.MetricPolicyUnavailableException;
import com.seasonplan.monitoring.application.port.ClimateMetricRepository;
import com.seasonplan.monitoring.application.port.MeasurementEvidenceRepository;
import com.seasonplan.monitoring.application.port.MetricAssessmentPolicy;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MetricIngestionTest {
  @Test
  void unavailableAssessmentCannotMutate() {
    var metrics = mock(ClimateMetricRepository.class);
    var evidence = mock(MeasurementEvidenceRepository.class);
    var service =
        new MetricIngestionService(
            mock(SeasonQueries.class),
            metrics,
            evidence,
            mock(com.seasonplan.response.api.MetricReactions.class),
            mock(CommandTransaction.class),
            mock(com.seasonplan.audit.api.AuditTrail.class),
            java.time.Clock.systemUTC(),
            new UnavailableMetricAssessmentPolicy());
    var actor = new CurrentActor(UUID.randomUUID(), "balancer", Set.of(ActorRole.CLIMATE_BALANCER));
    assertThatThrownBy(
            () ->
                service.record(
                    UUID.randomUUID(),
                    new MetricIngestion.Observation(
                        "north",
                        "manual",
                        "one",
                        "source-v1",
                        "temperature",
                        "CELSIUS",
                        java.math.BigDecimal.ONE,
                        java.time.Instant.EPOCH),
                    actor))
        .isInstanceOf(MetricPolicyUnavailableException.class);
    verifyNoInteractions(metrics, evidence);
  }

  @Test
  void assessmentAndEvidenceAreAppliedInOneOwnerTransaction() {
    var metrics = mock(ClimateMetricRepository.class);
    var evidence = mock(MeasurementEvidenceRepository.class);
    var seasons = mock(SeasonQueries.class);
    var policy = mock(MetricAssessmentPolicy.class);
    var reactions = mock(com.seasonplan.response.api.MetricReactions.class);
    CommandTransaction tx =
        new CommandTransaction() {
          public <T> T execute(UUID id, java.util.function.Supplier<T> work) {
            return work.get();
          }

          public <T> T create(java.util.function.Supplier<T> work) {
            return work.get();
          }
        };
    UUID planId = UUID.randomUUID();
    var plan = mock(SeasonFacts.class);
    when(seasons.get(planId)).thenReturn(plan);
    when(plan.targetTerritories()).thenReturn(List.of("north"));
    when(plan.status()).thenReturn(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    var spec = new com.seasonplan.response.api.MetricReactions.Reaction(null, null, null, null);
    when(policy.evaluate(eq(plan), any(), any(), any(), any()))
        .thenReturn(
            new MetricAssessmentPolicy.Assessment(
                java.math.BigDecimal.TEN,
                java.math.BigDecimal.ONE,
                new java.math.BigDecimal("0.25"),
                false,
                false,
                "target-v1",
                "deviation-v1",
                spec));
    var service =
        new MetricIngestionService(
            seasons,
            metrics,
            evidence,
            reactions,
            tx,
            mock(com.seasonplan.audit.api.AuditTrail.class),
            java.time.Clock.systemUTC(),
            policy);
    var actor = new CurrentActor(UUID.randomUUID(), "balancer", Set.of(ActorRole.CLIMATE_BALANCER));
    var observation =
        new MetricIngestion.Observation(
            "north",
            "manual",
            "one",
            "source-v1",
            "temperature",
            "CELSIUS",
            java.math.BigDecimal.ONE,
            java.time.Instant.EPOCH);
    var result = service.record(planId, observation, actor);
    assertThat(result.metric().deviationScore()).isEqualByComparingTo("0.25");
    assertThat(result.evidence().observation()).isEqualTo(observation);
    verify(evidence).insert(result.evidence());
    verify(metrics).save(result.metric());
    verify(reactions).react(planId, result.metric().id(), spec, actor.userId().toString());
  }

  @Test
  void educationalAssessmentReplaysWithoutDuplicateEffects() {
    var metrics = mock(ClimateMetricRepository.class);
    var evidence = mock(MeasurementEvidenceRepository.class);
    var seasons = mock(SeasonQueries.class);
    var reactions = mock(com.seasonplan.response.api.MetricReactions.class);
    var tx =
        new CommandTransaction() {
          public <T> T execute(UUID id, java.util.function.Supplier<T> work) {
            return work.get();
          }

          public <T> T create(java.util.function.Supplier<T> work) {
            return work.get();
          }
        };
    var id = UUID.randomUUID();
    var plan = mock(SeasonFacts.class);
    var rules = mock(com.seasonplan.reference.domain.ExecutionRuleSnapshot.class);
    when(seasons.get(id)).thenReturn(plan);
    when(plan.id()).thenReturn(id);
    when(plan.targetTerritories()).thenReturn(List.of("north"));
    when(plan.status()).thenReturn(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    when(plan.targetClimateMetrics()).thenReturn(Map.of("temperature", 20.0));
    when(plan.executionRules()).thenReturn(rules);
    when(rules.version()).thenReturn("rules-v1");
    when(rules.metrics())
        .thenReturn(
            Map.of(
                "temperature",
                new com.seasonplan.reference.domain.ExecutionRuleSnapshot.MetricSettings(
                    java.math.BigDecimal.ONE, "owner", 3600)));
    var actor = new CurrentActor(UUID.randomUUID(), "balancer", Set.of(ActorRole.CLIMATE_BALANCER));
    var observation =
        new MetricIngestion.Observation(
            "north",
            "manual",
            "event",
            "v1",
            "temperature",
            "CELSIUS",
            new java.math.BigDecimal("22"),
            java.time.Instant.EPOCH);
    var service =
        new MetricIngestionService(
            seasons,
            metrics,
            evidence,
            reactions,
            tx,
            mock(com.seasonplan.audit.api.AuditTrail.class),
            java.time.Clock.systemUTC(),
            new EducationalMetricAssessmentPolicy());
    var first = service.record(id, observation, actor);
    when(metrics.byImportKey("manual", "event")).thenReturn(Optional.of(first.metric()));
    when(evidence.find(first.metric().id())).thenReturn(Optional.of(first.evidence()));
    assertThat(service.record(id, observation, actor)).isEqualTo(first);
    verify(metrics, times(1)).save(any());
    verify(evidence, times(1)).insert(any());
    verify(reactions, times(1))
        .react(eq(id), eq(first.metric().id()), any(), eq(actor.userId().toString()));
    var conflict =
        new MetricIngestion.Observation(
            "north",
            "manual",
            "event",
            "v1",
            "temperature",
            "CELSIUS",
            new java.math.BigDecimal("23"),
            java.time.Instant.EPOCH);
    assertThatThrownBy(() -> service.record(id, conflict, actor))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void importIsDefensivelyCopiedAndBounded() {
    assertThatThrownBy(() -> new MetricIngestion.Batch(List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    var list = new ArrayList<MetricIngestion.Observation>();
    list.add(
        new MetricIngestion.Observation(
            "north",
            "sensor",
            "one",
            "source-v1",
            "temperature",
            "CELSIUS",
            java.math.BigDecimal.ONE,
            java.time.Instant.EPOCH));
    var batch = new MetricIngestion.Batch(list);
    list.clear();
    assertThat(batch.observations()).hasSize(1);
  }
}
