package com.seasonplan.workflows.adapter.in.web;
import com.seasonplan.work.api.*;
import com.seasonplan.identity.api.CurrentActorProvider;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.UUID;
@RestController
@PreAuthorize("isAuthenticated()")
public class ParticipantProvisionController {
    private final ParticipantProvisioning provisioning;
    private final CurrentActorProvider actors;
    public ParticipantProvisionController(ParticipantProvisioning provisioning, CurrentActorProvider actors) { this.provisioning = provisioning; this.actors = actors; }
    public record ProvisionBody(ParticipantFacts participant, UUID accountId) { }
    @PostMapping("/work-participants")
    public ParticipantFacts provision(@RequestBody ProvisionBody body) { return provisioning.provision(body.participant(), body.accountId(), actors.currentActor()); }
}
