package com.seasonplan.work.application;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.application.port.ParticipantProvisionPolicy;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.*;
public final class UnavailableParticipantProvisionPolicy implements ParticipantProvisionPolicy {
    public String version() { return "UNAVAILABLE"; }
    public void require(CurrentActor actor) { throw new com.seasonplan.work.api.WorkPolicyUnavailableException("participant-provision"); }
}
