package com.seasonplan.identity.adapter.in.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.LocalUserAdministration;
import com.seasonplan.identity.api.LocalUserAdministration.AccountSummary;
import com.seasonplan.identity.api.UserAdministrationException;
import com.seasonplan.identity.domain.ManagedUser;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.DomainValidationException;
import java.net.URI;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/** HTTP endpoints for admin user. */
@RestController
@RequestMapping("/admin/users")
public class AdminUserController {
  private final LocalUserAdministration users;
  private final CurrentActorProvider actors;

  /** Creates an admin user controller from the supplied users and actors. */
  public AdminUserController(LocalUserAdministration users, CurrentActorProvider actors) {
    this.users = users;
    this.actors = actors;
  }

  /** Lists account states and business roles without credentials. */
  @GetMapping
  public QueryPage<AccountSummary> list(
      @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
    QueryPage.Request page;
    try {
      page = new QueryPage.Request(limit, offset);
    } catch (DomainValidationException error) {
      throw new UserAdministrationException(
          UserAdministrationException.Kind.VALIDATION,
          "Укажите limit от 1 до 100 и offset от 0 до 100000.");
    }
    return users.listUsers(actors.currentActor(), page);
  }

  /** Processes a confirmed account deactivation. */
  @PostMapping("/{id}/deactivate")
  public ResponseEntity<Void> deactivate(
      @PathVariable UUID id, @RequestBody(required = false) DeactivationRequest request) {
    if (request == null || !BooleanNode.TRUE.equals(request.confirmed())) {
      throw new UserAdministrationException(
          UserAdministrationException.Kind.VALIDATION, "Подтвердите отключение учётной записи.");
    }
    users.deactivateUser(actors.currentActor(), id);
    return ResponseEntity.noContent().build();
  }

  /** Creates the managed user. */
  @PostMapping
  public ResponseEntity<ManagedUser> create(@RequestBody CreateUserRequest request) {
    var command =
        new LocalUserAdministration.CreateUserCommand(
            request.username(), request.displayName(), request.password(), request.roles());
    ManagedUser user = users.createUser(actors.currentActor(), command);
    URI location =
        ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{id}")
            .buildAndExpand(user.id())
            .toUri();
    return ResponseEntity.created(location).body(user);
  }

  /** The confirmation must be a JSON boolean, not a coerced string or number. */
  public record DeactivationRequest(JsonNode confirmed) {}

  /** Inputs for create user. */
  public record CreateUserRequest(
      String username, String displayName, String password, Set<ActorRole> roles) {}
}
