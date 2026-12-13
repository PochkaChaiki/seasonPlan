package com.seasonplan.response.adapter.in.scheduling;

import com.seasonplan.response.application.CorrectionEscalationService;
import org.springframework.scheduling.annotation.Scheduled;

public final class CorrectionEscalationScheduler {
  private final CorrectionEscalationService worker;

  public CorrectionEscalationScheduler(CorrectionEscalationService worker) {
    this.worker = worker;
  }

  @Scheduled(fixedDelayString = "${seasonplan.deadline-jobs.correction-delay-ms:60000}")
  public void poll() {
    worker.seed();
    for (int i = 0; i < 10; i++) if (!worker.runOne()) break;
  }
}
