package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.domain.AssignmentStatus;
import java.util.UUID;

record FairyAssignmentResponse(
    UUID id,
    UUID magicTaskId,
    String fairyId,
    String role,
    String talent,
    AssignmentStatus status) {
  static FairyAssignmentResponse from(AssignmentFacts assignment) {
    return new FairyAssignmentResponse(
        assignment.id(),
        assignment.magicTaskId(),
        assignment.fairyId(),
        assignment.role(),
        assignment.talent(),
        assignment.status());
  }
}
