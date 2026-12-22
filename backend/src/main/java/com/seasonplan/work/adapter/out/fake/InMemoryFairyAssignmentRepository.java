package com.seasonplan.work.adapter.out.fake;

import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory implementation of fairy assignment repository for local use and tests. */
public class InMemoryFairyAssignmentRepository implements FairyAssignmentRepository {
  private final Map<UUID, FairyAssignment> assignments = new ConcurrentHashMap<>();

  /** Single-threaded educational adapter; concurrent commands require the JDBC adapter. */
  @Override
  public void lockParticipants(List<String> fairyIds) {}

  @Override
  public FairyAssignment save(FairyAssignment assignment, String actorId) {
    assignments.put(assignment.id(), assignment);
    return assignment;
  }

  @Override
  public List<FairyAssignment> findByMagicTaskId(UUID magicTaskId) {
    return assignments.values().stream()
        .filter(assignment -> assignment.magicTaskId().equals(magicTaskId))
        .toList();
  }

  @Override
  public List<FairyAssignment> findConfirmedByFairyId(String fairyId) {
    return assignments.values().stream()
        .filter(assignment -> assignment.fairyId().equals(fairyId))
        .filter(assignment -> assignment.status() == AssignmentStatus.CONFIRMED)
        .toList();
  }
}
