package com.seasonplan.work.application.port;

import com.seasonplan.work.domain.MagicTask;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for magic task records. */
public interface MagicTaskRepository {
  /** Saves the task. */
  MagicTask save(MagicTask task, String actorId);

  /** Finds a magic task by ID. */
  Optional<MagicTask> findById(UUID id);

  /** Finds a magic task by season plan ID. */
  List<MagicTask> findBySeasonPlanId(UUID seasonPlanId);
}
