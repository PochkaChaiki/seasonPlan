package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.util.UUID;

record MagicTaskResponse(
    UUID id,
    UUID seasonPlanId,
    String title,
    String description,
    String requiredTalent,
    TimeWindow timeWindow,
    MagicTaskStatus status,
    String category) {
  static MagicTaskResponse from(TaskFacts task) {
    return new MagicTaskResponse(
        task.id(),
        task.seasonPlanId(),
        task.title(),
        task.description(),
        task.requiredTalent(),
        task.timeWindow(),
        task.status(),
        task.category());
  }
}
