package com.seasonplan.work.api;

import java.util.List;

/** Read operations for participant. */
public interface ParticipantQueries {
  /** Returns the participant facts by participant ID. */
  ParticipantFacts get(String participantId);

  /** Finds the participant facts matching the supplied criteria. */
  List<ParticipantFacts> find(String talent, int limit, int offset);
}
