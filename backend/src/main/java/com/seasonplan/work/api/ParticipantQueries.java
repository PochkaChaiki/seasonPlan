package com.seasonplan.work.api;
import java.util.List;
public interface ParticipantQueries {
    ParticipantFacts get(String participantId);
    List<ParticipantFacts> find(String talent, int limit, int offset);
}
