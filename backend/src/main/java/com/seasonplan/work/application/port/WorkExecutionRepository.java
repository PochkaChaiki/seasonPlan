package com.seasonplan.work.application.port;
import com.seasonplan.work.api.ExecutionFacts;
import java.util.*;
public interface WorkExecutionRepository {
    Optional<ExecutionFacts> find(UUID operationId);
    List<ExecutionFacts> history(UUID taskId);
    void insert(ExecutionFacts facts);
}
