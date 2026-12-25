package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.util.List;
import java.util.UUID;

/** Work read operations that require their own actor scope. */
public interface WorkDiscovery {
  /** Open work either assigned to the caller or not assigned to anyone. */
  enum Scope {
    OWN,
    FREE
  }

  /** A current assignment of the linked participant, not an assignment directory entry. */
  record OpenAssignment(UUID id, String role, AssignmentStatus status) {}

  /** Task facts safe to show without plan detail or peer assignment access. */
  record OpenTask(
      UUID id,
      String title,
      String requiredTalent,
      String category,
      MagicTaskStatus status,
      TimeWindow timeWindow,
      String seasonType,
      SeasonPlanStatus seasonStatus,
      List<OpenAssignment> assignments) {
    /** Makes the detached assignment list immutable. */
    public OpenTask {
      assignments = List.copyOf(assignments);
    }
  }

  /** Categories accepted by the plan's pinned rules for task creation. */
  record CreationOptions(List<String> categories) {
    /** Makes the detached category list immutable. */
    public CreationOptions {
      categories = List.copyOf(categories);
    }
  }

  /** The active participant account must be linked before it can discover work. */
  final class RegistrationRequired extends RuntimeException {
    /** Creates the registration guidance error. */
    public RegistrationRequired() {
      super("Обратитесь к координатору для регистрации и привязки учётной записи участника.");
    }
  }

  /** Reads a bounded page for the current linked participant. */
  QueryPage<OpenTask> openTasks(CurrentActor actor, Scope scope, QueryPage.Request page);

  /** Reads the pinned category options after enforcing the task creation role. */
  CreationOptions creationOptions(CurrentActor actor, UUID planId);
}
