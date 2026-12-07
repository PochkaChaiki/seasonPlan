package com.seasonplan.workflows.adapter.in.web;
import com.seasonplan.ritual.api.*;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.identity.api.CurrentActorProvider;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.*;
@RestController
@PreAuthorize("isAuthenticated()")
public class RitualController {
    private final RitualCommands commands;
    private final RitualQueries queries;
    private final CurrentActorProvider actors;
    public RitualController(RitualCommands commands, RitualQueries queries, CurrentActorProvider actors) {
        this.commands = commands; this.queries = queries; this.actors = actors;
    }
    public record StartBody(UUID operationId) { }
    @PostMapping("/season-plans/{id}/ritual-sessions")
    public RitualCommands.Started start(@PathVariable UUID id, @RequestBody StartBody body) {
        return commands.start(new RitualCommands.Start(body.operationId(), id), actors.currentActor());
    }
    @PostMapping("/ritual-sessions/{id}/events")
    public RitualSession event(@PathVariable UUID id, @RequestBody EventBody body) {
        return commands.event(new RitualCommands.ProtocolEvent(id, body.type(), body.payload()), actors.currentActor());
    }
    public record EventBody(String type, String payload) { }
    @PostMapping("/ritual-sessions/{id}/finish")
    public RitualSession finish(@PathVariable UUID id, @RequestBody FinishBody body) {
        return commands.finish(new RitualCommands.Finish(id, body.failureCode(), body.failureMessage()), actors.currentActor());
    }
    public record FinishBody(String failureCode, String failureMessage) { }
    @GetMapping("/season-plans/{id}/ritual-sessions")
    public List<RitualSession> history(@PathVariable UUID id) { return queries.forPlan(id); }
}
