package com.seasonplan.work.application.port;
import com.seasonplan.work.api.ReplacementFacts;
import java.util.*;
public interface AssignmentReplacementRepository {
    Optional<ReplacementFacts> find(UUID operationId);
    void insert(ReplacementFacts facts);
}
