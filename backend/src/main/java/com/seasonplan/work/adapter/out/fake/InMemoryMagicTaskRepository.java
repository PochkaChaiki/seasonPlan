package com.seasonplan.work.adapter.out.fake;

import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.domain.MagicTask;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory implementation of magic task repository for local use and tests. */
public class InMemoryMagicTaskRepository implements MagicTaskRepository {
  private final Map<UUID, MagicTask> tasks = new ConcurrentHashMap<>();

  @Override
  public MagicTask save(MagicTask task, String actorId) {
    tasks.put(task.id(), task);
    return task;
  }

  @Override
  public Optional<MagicTask> findById(UUID id) {
    return Optional.ofNullable(tasks.get(id));
  }

  @Override
  public List<MagicTask> findBySeasonPlanId(UUID seasonPlanId) {
    return tasks.values().stream()
        .filter(task -> task.seasonPlanId().equals(seasonPlanId))
        .toList();
  }
}
