package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.shared.domain.TimeWindow;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Scoped reads and versioned updates of linked participant facts. */
public interface ParticipantProfiles {
  /** Current facts and the edit token shared across both entry points. */
  record Snapshot(ParticipantFacts facts, UUID version) {}

  /** Facts needed to list a linked profile in the editor directory. */
  record DirectoryEntry(String id, String displayName, List<String> talents) {}

  /** Lists linked profiles which a coordinator can open in the editor. */
  List<DirectoryEntry> listEditable(int limit, int offset, CurrentActor actor);

  /** Gets linked participant facts for a coordinator. */
  Snapshot get(String participantId, CurrentActor actor);

  /** Gets the facts linked to the active participant account. */
  Snapshot getOwn(CurrentActor actor);

  /** Replaces the editable facts for a coordinator. */
  Snapshot update(
      String participantId,
      UUID version,
      String displayName,
      Set<String> talents,
      List<TimeWindow> availability,
      CurrentActor actor);

  /** Replaces only the talents linked to the active participant account. */
  Snapshot updateOwnTalents(UUID version, Set<String> talents, CurrentActor actor);
}
