package com.seasonplan.identity.domain;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.UserAdministrationException;
import java.util.UUID;

/**
 * Account authorization and credential evidence rules. Cryptographic verification is supplied as a
 * fact.
 */
public final class AccountAdministrationPolicy {
  private AccountAdministrationPolicy() {}

  /** Checks the administrator before allowing the operation. */
  public static void requireAdministrator(CurrentActor actor) {
    if (actor == null || !actor.systemAdministrator()) {
      throw new AccessDeniedForRoleException("system administrator is required");
    }
  }

  /** Protects the current account and every system administrator from deactivation. */
  public static void requireDeactivationTarget(CurrentActor actor, UUID id, boolean administrator) {
    if (actor.userId().equals(id) || administrator) {
      throw new UserAdministrationException(
          UserAdministrationException.Kind.ACCOUNT_PROTECTED,
          "Нельзя отключить свою учётную запись или запись системного администратора.");
    }
  }

  /** Reports whether the caller can verify. */
  public static boolean canVerify(String password, String hash) {
    return password != null && !password.isBlank() && hash != null;
  }

  /** Checks the current password before allowing the operation. */
  public static void requireCurrentPassword(String password, String hash, boolean matches) {
    if (!canVerify(password, hash) || !matches) {
      throw new UserAdministrationException(
          UserAdministrationException.Kind.INVALID_CURRENT_PASSWORD,
          "Current password is incorrect");
    }
  }

  /** Initializes the required. */
  public static boolean bootstrapRequired(boolean administratorExists) {
    return !administratorExists;
  }
}
