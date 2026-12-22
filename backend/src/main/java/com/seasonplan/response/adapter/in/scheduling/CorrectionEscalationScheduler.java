package com.seasonplan.response.adapter.in.scheduling;

import com.seasonplan.response.application.CorrectionEscalationService;
import org.springframework.scheduling.annotation.Scheduled;

/** Scheduled entry point for correction escalation. */
public final class CorrectionEscalationScheduler {
  private final CorrectionEscalationService worker;

  /** Creates a correction escalation scheduler with the supplied worker. */
  public CorrectionEscalationScheduler(CorrectionEscalationService worker) {
    this.worker = worker;
  }

  /** Polls the correction escalation. */
  @Scheduled(fixedDelayString = "${seasonplan.deadline-jobs.correction-delay-ms:60000}")
  public void poll() {
    worker.seed();
    for (int i = 0; i < 10; i++) {
      if (!worker.runOne()) {
        break;
      }
    }
  }
}
