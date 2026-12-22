package com.seasonplan.work.application.port;

import com.seasonplan.work.domain.FairyAssignment;
import java.util.List;
import java.util.UUID;

/** Persistence operations for fairy assignment records. */
public interface FairyAssignmentRepository {
  /** Hold sorted participant-scope locks until the current command transaction ends. */
  void lockParticipants(List<String> fairyIds);

  /** Saves the assignment. */
  FairyAssignment save(FairyAssignment assignment, String actorId);

  /** Finds a fairy assignment by magic task ID. */
  List<FairyAssignment> findByMagicTaskId(UUID magicTaskId);

  /** Finds the confirmed by fairy ID. */
  List<FairyAssignment> findConfirmedByFairyId(String fairyId);
}
