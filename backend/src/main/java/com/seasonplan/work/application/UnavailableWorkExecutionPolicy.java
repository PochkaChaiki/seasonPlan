package com.seasonplan.work.application;
import com.seasonplan.work.application.port.WorkExecutionPolicy;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.*;
public final class UnavailableWorkExecutionPolicy implements WorkExecutionPolicy {
    public String version() { return "UNAVAILABLE"; }
    public void require(CurrentActor actor, ExecutionRequest request) { throw new com.seasonplan.work.api.WorkPolicyUnavailableException("work-execution"); }
}
