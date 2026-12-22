package com.seasonplan.identity.application.port;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.LocalUserAdministration.AccountSummary;
import com.seasonplan.shared.application.QueryPage;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Account storage participating in the enclosing AccountTransaction; credentials are encoded hashes
 * only.
 */
public interface UserAccountRepository {
  /** Reports whether the user account has a system administrator. */
  boolean hasSystemAdministrator();

  /** Inserts the ID. */
  void insert(
      UUID id,
      String username,
      String displayName,
      boolean systemAdministrator,
      Set<ActorRole> roles,
      String encodedHash);

  /**
   * Returns the current hash, holding its account lock until transaction completion; empty means no
   * credential.
   */
  Optional<String> lockCredentialHash(UUID userId);

  /** Reads a bounded page in username order. */
  QueryPage<AccountSummary> list(QueryPage.Request page);

  /** Reads current state and holds the account lock until transaction completion. */
  Optional<AccountState> lockAccount(UUID id);

  /** Reads unresolved linked work after the account lock has been acquired. */
  Optional<OutstandingWork> deactivationBlocker(UUID id);

  /** Changes only the account's enabled flag. */
  void deactivate(UUID id);

  /** Account state needed by the deactivation policy. */
  record AccountState(boolean enabled, boolean administrator) {}

  /** Work that must be resolved first, in order of precedence. */
  enum OutstandingWork {
    ASSIGNMENTS,
    CORRECTIONS,
    PLANS
  }

  /** Updates the credentials. */
  void updateCredentials(UUID userId, String username, String encodedHash);
}
