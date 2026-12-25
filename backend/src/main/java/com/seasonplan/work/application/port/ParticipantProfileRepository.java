package com.seasonplan.work.application.port;

import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProfiles.DirectoryEntry;
import com.seasonplan.work.api.ParticipantProfiles.Snapshot;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Persistence contract for linked participant profiles. */
public interface ParticipantProfileRepository {
  /** A profile and its immutable server-side account link. */
  record LinkedProfile(Snapshot snapshot, UUID accountId) {}

  /** Facts that must remain valid for a current unresolved assignment. */
  record WorkRequirement(String talent, TimeWindow window) {}

  /** Lists linked profile entries by participant ID. */
  List<DirectoryEntry> listLinked(int limit, int offset);

  /** Reads a linked profile and its version in one snapshot. */
  Optional<LinkedProfile> findByParticipant(String participantId);

  /** Reads only the profile linked to the specified account. */
  Optional<LinkedProfile> findByAccount(UUID accountId);

  /** Confirms the actor is enabled and serializes the edit with account deactivation. */
  boolean lockActiveActor(UUID actorId);

  /** Lists all current requirements for the participant under the assignment lock. */
  List<WorkRequirement> unresolvedWork(String participantId);

  /** Updates only editable profile facts if the version still matches. */
  boolean update(ParticipantFacts facts, UUID expectedVersion, UUID actorId);

  /** Updates only the talent set and profile version if the version still matches. */
  boolean updateTalents(
      String participantId, Set<String> talents, UUID expectedVersion, UUID actorId);
}
