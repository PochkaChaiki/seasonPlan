package com.seasonplan.identity.api;

import com.seasonplan.identity.domain.AccountValidation;
import com.seasonplan.identity.domain.ManagedUser;
import com.seasonplan.shared.application.QueryPage;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Application boundary for local account provisioning and self-service credential changes. */
public interface LocalUserAdministration {
  /** Creates the user. */
  ManagedUser createUser(CurrentActor actor, CreateUserCommand command);

  /** Lists enabled and disabled accounts without credential data. */
  QueryPage<AccountSummary> listUsers(CurrentActor actor, QueryPage.Request page);

  /** Disables an account without removing its credentials, roles or history. */
  void deactivateUser(CurrentActor actor, UUID accountId);

  /** Updates the own credentials. */
  void updateOwnCredentials(CurrentActor actor, CredentialChangeCommand command);

  /** Creates the initial system administrator. */
  void createInitialSystemAdministrator(String username, String displayName, String password);

  /** Credential-free account state. */
  record AccountSummary(
      UUID id,
      String username,
      String displayName,
      boolean enabled,
      boolean administrator,
      List<ActorRole> roles) {
    public AccountSummary {
      roles = List.copyOf(roles);
    }
  }

  /** Create user command for local user administration. */
  record CreateUserCommand(
      String username, String displayName, String password, Set<ActorRole> roles) {
    public CreateUserCommand {
      username = AccountValidation.username(username);
      displayName = AccountValidation.displayName(displayName);
      password = AccountValidation.password(password);
      roles = AccountValidation.roles(roles);
    }
  }

  /** Credential change command for local user administration. */
  record CredentialChangeCommand(String currentPassword, String username, String newPassword) {
    public CredentialChangeCommand {
      username = AccountValidation.username(username);
      newPassword = AccountValidation.password(newPassword);
    }
  }
}
