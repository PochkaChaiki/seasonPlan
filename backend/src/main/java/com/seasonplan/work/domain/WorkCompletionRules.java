package com.seasonplan.work.domain;

import com.seasonplan.work.api.RequiredWorkFacts;
import com.seasonplan.work.api.TaskFacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Business constraints for work completion. */
public final class WorkCompletionRules {
  private WorkCompletionRules() {}

  /** Returns the project. */
  public static List<RequiredWorkFacts> project(
      Set<String> requiredCategories, List<TaskFacts> tasks) {
    var result = new ArrayList<RequiredWorkFacts>();
    for (String category : new TreeSet<>(requiredCategories)) {
      var matching = tasks.stream().filter(t -> category.equals(t.category())).toList();
      if (matching.isEmpty()) {
        result.add(new RequiredWorkFacts(null, category, false));
      }
      for (var task : matching) {
        result.add(
            new RequiredWorkFacts(task.id(), category, task.status() == MagicTaskStatus.COMPLETED));
      }
    }
    return List.copyOf(result);
  }
}
