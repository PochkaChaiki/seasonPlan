package com.seasonplan.work.adapter.in.scheduling;

import com.seasonplan.work.application.TaskDeadlineService;
import org.springframework.scheduling.annotation.Scheduled;

public final class TaskDeadlineScheduler {
  private final TaskDeadlineService worker;

  public TaskDeadlineScheduler(TaskDeadlineService worker) {
    this.worker = worker;
  }

  @Scheduled(fixedDelay = 60000)
  public void poll() {
    worker.seed();
    for (int i = 0; i < 10; i++) if (!worker.runOne()) break;
  }
}
