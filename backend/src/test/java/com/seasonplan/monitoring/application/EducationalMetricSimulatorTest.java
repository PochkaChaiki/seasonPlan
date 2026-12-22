package com.seasonplan.monitoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seasonplan.monitoring.adapter.out.fake.EducationalMetricSimulator;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EducationalMetricSimulatorTest {
  private final UUID planId = UUID.fromString("e818e84b-05df-4d53-a7b9-bc0e8e78ec8d");
  private final SeasonQueries seasons = mock(SeasonQueries.class);
  private final SeasonFacts plan = mock(SeasonFacts.class);
  private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T10:00:25Z"), ZoneOffset.UTC);

  private EducationalMetricSimulator simulator() {
    return new EducationalMetricSimulator(planId, "north", 60, seasons, clock);
  }

  private void active() {
    when(seasons.get(planId)).thenReturn(plan);
    when(plan.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    when(plan.targetTerritories()).thenReturn(List.of("north"));
  }

  @Test
  void cursorSeedsWithoutObservationsAndRetriesAreStable() {
    active();
    var source = simulator();
    var first = source.fetch(planId, EducationalMetricSimulator.SOURCE, "", 100);
    assertThat(first.observations()).isEmpty();
    assertThat(first.nextCursor()).isEqualTo("2026-01-01T10:00:00Z");
    var page = source.fetch(planId, EducationalMetricSimulator.SOURCE, first.nextCursor(), 100);
    assertThat(page)
        .isEqualTo(
            source.fetch(planId, EducationalMetricSimulator.SOURCE, first.nextCursor(), 100));
    assertThat(page.observations())
        .singleElement()
        .satisfies(
            o -> {
              assertThat(o.territory()).isEqualTo("north");
              assertThat(o.metric()).isEqualTo("temperature");
              assertThat(o.unit()).isEqualTo("CELSIUS");
              assertThat(o.observedAt()).isEqualTo(Instant.parse(first.nextCursor()));
              assertThat(o.eventId()).contains(planId.toString(), first.nextCursor());
            });
    assertThat(page.nextCursor()).isEqualTo("2026-01-01T10:01:00Z");
  }

  @Test
  void onlyMappedActivePlanIsAuthorized() {
    active();
    var source = simulator();
    assertThat(source.authorize(planId, EducationalMetricSimulator.SOURCE).roles()).isNotEmpty();
    assertThatThrownBy(() -> source.authorize(UUID.randomUUID(), EducationalMetricSimulator.SOURCE))
        .isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> source.authorize(planId, "other"))
        .isInstanceOf(RuntimeException.class);
    when(plan.status()).thenReturn(SeasonPlanStatus.COMPLETED);
    assertThatThrownBy(() -> source.authorize(planId, EducationalMetricSimulator.SOURCE))
        .isInstanceOf(RuntimeException.class);
    when(plan.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    when(plan.targetTerritories()).thenReturn(List.of("south"));
    assertThatThrownBy(() -> source.fetch(planId, EducationalMetricSimulator.SOURCE, "", 1))
        .isInstanceOf(RuntimeException.class);
  }

  @Test
  void importWorkerRetriesTheSameObservationAndDoesNotFetchTerminalPlans() {
    active();
    var source = simulator();
    var jobs = mock(com.seasonplan.monitoring.application.port.MetricImportJobs.class);
    var ingestion = mock(com.seasonplan.monitoring.api.MetricIngestion.class);
    var tx =
        new CommandTransaction() {
          public <T> T execute(UUID id, java.util.function.Supplier<T> work) {
            return work.get();
          }

          public <T> T create(java.util.function.Supplier<T> work) {
            return work.get();
          }
        };
    var job =
        new com.seasonplan.monitoring.application.port.MetricImportJobs.Job(
            UUID.randomUUID(),
            planId,
            EducationalMetricSimulator.SOURCE,
            "2026-01-01T10:00:00Z",
            60,
            1,
            UUID.randomUUID(),
            null);
    when(jobs.claim(any())).thenReturn(Optional.of(job));
    doThrow(new IllegalStateException("checkpoint failed"))
        .doNothing()
        .when(jobs)
        .complete(eq(job), anyString(), anyString(), any());
    var worker =
        new MetricImportService(
            jobs,
            source,
            ingestion,
            tx,
            mock(com.seasonplan.audit.api.AuditTrail.class),
            source,
            clock);
    worker.runOne();
    worker.runOne();
    var batches =
        org.mockito.ArgumentCaptor.forClass(
            com.seasonplan.monitoring.api.MetricIngestion.Batch.class);
    verify(ingestion, times(2)).importMetrics(eq(planId), batches.capture(), any());
    assertThat(batches.getAllValues().get(0)).isEqualTo(batches.getAllValues().get(1));
    verify(jobs).fail(eq(job), any(), eq("SOURCE_IMPORT_UNAVAILABLE"));
    when(plan.status()).thenReturn(SeasonPlanStatus.ARCHIVED);
    worker.runOne();
    verify(ingestion, times(2)).importMetrics(eq(planId), any(), any());
  }

  @Test
  void invalidSettingsAndCursorFailClosed() {
    assertThatThrownBy(() -> new EducationalMetricSimulator(planId, "north", 59, seasons, clock))
        .isInstanceOf(IllegalArgumentException.class);
    active();
    var source = simulator();
    assertThatThrownBy(() -> source.fetch(planId, EducationalMetricSimulator.SOURCE, "bad", 1))
        .isInstanceOf(RuntimeException.class);
  }
}
