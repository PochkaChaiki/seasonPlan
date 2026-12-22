package com.seasonplan.monitoring.application;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.monitoring.adapter.in.scheduling.MetricImportScheduler;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.application.port.MetricImportJobs;
import com.seasonplan.monitoring.application.port.MetricSourceClient;
import com.seasonplan.season.api.CommandTransaction;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MetricImportSchedulerTest {
  @Test
  void schedulerIsBoundedAndAbsentSystemAuthorityNeverFetches() {
    var jobs = mock(MetricImportJobs.class);
    var source = mock(MetricSourceClient.class);
    var ingestion = mock(MetricIngestion.class);
    var job =
        new MetricImportJobs.Job(
            UUID.randomUUID(), UUID.randomUUID(), "sensor", "", 60, 5, UUID.randomUUID(), null);
    when(jobs.claim(any())).thenReturn(Optional.of(job));
    var worker =
        new MetricImportService(
            jobs,
            source,
            ingestion,
            mock(CommandTransaction.class),
            mock(AuditTrail.class),
            new UnavailableMetricSourcePolicy(),
            Clock.systemUTC());
    new MetricImportScheduler(worker).poll();
    verify(jobs, times(10)).claim(any());
    verify(jobs, times(10)).fail(eq(job), any(), eq("SOURCE_IMPORT_UNAVAILABLE"));
    verifyNoInteractions(source, ingestion);
  }
}
