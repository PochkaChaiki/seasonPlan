package com.seasonplan.monitoring.adapter.in.scheduling;

import com.seasonplan.monitoring.application.MetricImportService;
import org.springframework.scheduling.annotation.Scheduled;

/** Scheduled entry point for metric import. */
public final class MetricImportScheduler {
  private final MetricImportService worker;

  /** Creates a metric import scheduler with the supplied worker. */
  public MetricImportScheduler(MetricImportService worker) {
    this.worker = worker;
  }

  /** Polls the metric import. */
  @Scheduled(fixedDelay = 60000)
  public void poll() {
    for (int i = 0; i < 10; i++) {
      if (!worker.runOne()) {
        break;
      }
    }
  }
}
