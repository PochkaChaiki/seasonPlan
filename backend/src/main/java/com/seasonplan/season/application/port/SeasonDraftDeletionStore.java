package com.seasonplan.season.application.port;

import com.seasonplan.season.api.DraftDeletionBlockedException.Reason;
import java.util.Optional;
import java.util.UUID;

/** Database safeguards for the season owner's draft-deletion transaction. */
public interface SeasonDraftDeletionStore {
  /** Checks the durable dependencies while the caller holds the per-plan write lock. */
  Optional<Reason> blocker(UUID id);

  /** Changes only the tombstone and edit version of the locked plan. */
  void tombstone(UUID id, UUID expectedVersion);
}
