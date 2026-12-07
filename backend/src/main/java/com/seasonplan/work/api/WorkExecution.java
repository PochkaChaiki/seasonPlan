package com.seasonplan.work.api;
import com.seasonplan.identity.api.CurrentActor;
import java.util.*;
public interface WorkExecution {
    ExecutionFacts record(ExecutionRequest request, CurrentActor actor);
    List<ExecutionFacts> history(UUID taskId);
}
