package com.seasonplan.monitoring.adapter.in.scheduling;

import com.seasonplan.monitoring.application.MetricImportService;
import org.springframework.scheduling.annotation.Scheduled;

public final class MetricImportScheduler {
  private final MetricImportService worker;

  public MetricImportScheduler(MetricImportService worker) {
    this.worker = worker;
  }

  @Scheduled(fixedDelay = 60000)
  public void poll() {
    for (int i = 0; i < 10; i++) if (!worker.runOne()) break;
  }
}
