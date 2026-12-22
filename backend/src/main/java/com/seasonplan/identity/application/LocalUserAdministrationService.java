package com.seasonplan.identity.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LocalUserAdministration;
import com.seasonplan.identity.api.UserAdministrationException;
import com.seasonplan.identity.api.UserAdministrationException.Kind;
import com.seasonplan.identity.application.port.AccountDeactivationAudit;
import com.seasonplan.identity.application.port.AccountTransaction;
import com.seasonplan.identity.application.port.PasswordHasher;
import com.seasonplan.identity.application.port.UserAccountRepository;
import com.seasonplan.identity.application.port.UserAccountRepository.OutstandingWork;
import com.seasonplan.identity.domain.AccountAdministrationPolicy;
import com.seasonplan.identity.domain.AccountValidation;
import com.seasonplan.identity.domain.ManagedUser;
import com.seasonplan.shared.application.QueryPage;
import java.util.Set;
import java.util.UUID;

/** Coordinates local user administration operations. */
public class LocalUserAdministrationService implements LocalUserAdministration {
  private final UserAccountRepository accounts;
  private final PasswordHasher passwords;
  private final AccountTransaction transactions;
  private final AccountDeactivationAudit deactivationAudit;

  /** Creates a local user administration service with its required collaborators. */
  public LocalUserAdministrationService(
      UserAccountRepository accounts,
      PasswordHasher passwords,
      AccountTransaction transactions,
      AccountDeactivationAudit deactivationAudit) {
    this.accounts = accounts;
    this.passwords = passwords;
    this.transactions = transactions;
    this.deactivationAudit = deactivationAudit;
  }

  @Override
  public ManagedUser createUser(CurrentActor actor, CreateUserCommand command) {
    AccountAdministrationPolicy.requireAdministrator(actor);
    return transactions.execute(
        () -> {
          UUID id = UUID.randomUUID();
          accounts.insert(
              id,
              command.username(),
              command.displayName(),
              false,
              command.roles(),
              passwords.encode(command.password()));
          return new ManagedUser(
              id, command.username(), command.displayName(), true, command.roles());
        });
  }

  @Override
  public QueryPage<AccountSummary> listUsers(CurrentActor actor, QueryPage.Request page) {
    AccountAdministrationPolicy.requireAdministrator(actor);
    return accounts.list(page);
  }

  @Override
  public void deactivateUser(CurrentActor actor, UUID accountId) {
    AccountAdministrationPolicy.requireAdministrator(actor);
    transactions.execute(
        () -> {
          var target =
              accounts
                  .lockAccount(accountId)
                  .orElseThrow(
                      () ->
                          new UserAdministrationException(
                              Kind.ACCOUNT_NOT_FOUND, "Учётная запись не найдена."));
          AccountAdministrationPolicy.requireDeactivationTarget(
              actor, accountId, target.administrator());
          if (!target.enabled()) {
            return null;
          }
          accounts
              .deactivationBlocker(accountId)
              .ifPresent(
                  work -> {
                    throw unresolved(work);
                  });
          accounts.deactivate(accountId);
          deactivationAudit.append(actor.userId(), accountId);
          return null;
        });
  }

  private UserAdministrationException unresolved(OutstandingWork work) {
    return switch (work) {
      case ASSIGNMENTS ->
          new UserAdministrationException(
              Kind.ACCOUNT_HAS_UNRESOLVED_ASSIGNMENTS,
              "Сначала переназначьте незавершённые задания этой учётной записи.");
      case CORRECTIONS ->
          new UserAdministrationException(
              Kind.ACCOUNT_HAS_UNRESOLVED_CORRECTIONS,
              "Сначала завершите или отмените открытые корректирующие действия.");
      case PLANS ->
          new UserAdministrationException(
              Kind.ACCOUNT_HAS_UNRESOLVED_PLANS,
              "Сначала завершите согласование планов, созданных этой учётной записью.");
    };
  }

  @Override
  public void updateOwnCredentials(CurrentActor actor, CredentialChangeCommand command) {
    transactions.execute(
        () -> {
          String hash = accounts.lockCredentialHash(actor.userId()).orElse(null);
          boolean matches =
              AccountAdministrationPolicy.canVerify(command.currentPassword(), hash)
                  && passwords.matches(command.currentPassword(), hash);
          AccountAdministrationPolicy.requireCurrentPassword(
              command.currentPassword(), hash, matches);
          accounts.updateCredentials(
              actor.userId(), command.username(), passwords.encode(command.newPassword()));
          return null;
        });
  }

  @Override
  public void createInitialSystemAdministrator(
      String username, String displayName, String password) {
    transactions.execute(
        () -> {
          if (!AccountAdministrationPolicy.bootstrapRequired(accounts.hasSystemAdministrator())) {
            return null;
          }
          String normalizedUsername = AccountValidation.username(username);
          String validDisplayName = AccountValidation.displayName(displayName);
          String validPassword = AccountValidation.password(password);
          accounts.insert(
              UUID.randomUUID(),
              normalizedUsername,
              validDisplayName,
              true,
              Set.of(),
              passwords.encode(validPassword));
          return null;
        });
  }
}
