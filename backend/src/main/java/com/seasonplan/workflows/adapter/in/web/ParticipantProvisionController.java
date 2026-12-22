package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProvisioning;
import com.seasonplan.work.api.ParticipantProvisioning.EligibleAccount;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for participant provision. */
@RestController
@PreAuthorize("isAuthenticated()")
public class ParticipantProvisionController {
  private final ParticipantProvisioning provisioning;
  private final CurrentActorProvider actors;

  /** Creates a participant provision controller from the supplied provisioning and actors. */
  public ParticipantProvisionController(
      ParticipantProvisioning provisioning, CurrentActorProvider actors) {
    this.provisioning = provisioning;
    this.actors = actors;
  }

  /** HTTP request body for provision. */
  public record ProvisionBody(ParticipantFacts participant, UUID accountId) {}

  /** Lists the eligible accounts for registration. */
  @GetMapping("/work-participants/registration/eligible-accounts")
  public QueryPage<EligibleAccount> eligibleAccounts(
      @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
    return provisioning.eligibleAccounts(limit, offset, actors.currentActor());
  }

  /** Provisions the participant facts and links the selected account. */
  @PostMapping("/work-participants")
  public ParticipantFacts provision(@RequestBody ProvisionBody body) {
    return provisioning.provision(body.participant(), body.accountId(), actors.currentActor());
  }
}
