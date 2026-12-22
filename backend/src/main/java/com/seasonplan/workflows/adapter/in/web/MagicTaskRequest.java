package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.TaskDraft;
import com.seasonplan.work.domain.MagicTaskStatus;

record MagicTaskRequest(
    String title,
    String description,
    String requiredTalent,
    TimeWindow timeWindow,
    MagicTaskStatus status,
    String category) {
  TaskDraft toDraft() {
    return new TaskDraft(title, description, requiredTalent, timeWindow, status, category);
  }
}
