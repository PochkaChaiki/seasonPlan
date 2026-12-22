package com.seasonplan.identity.adapter.out.persistence;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.LocalUserAdministration.AccountSummary;
import com.seasonplan.identity.api.UserAdministrationException;
import com.seasonplan.identity.application.port.UserAccountRepository;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.QueryPage;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/** PostgreSQL implementation of the user account repository contract. */
public class JdbcUserAccountRepository implements UserAccountRepository {
  private static final String ACCOUNT_LIST =
      """
      select u.id, u.username, u.display_name, u.enabled, u.system_admin,
             array(select r.role from user_roles r where r.user_id = u.id order by r.role) as roles
        from users u
      """;

  private final JdbcTemplate jdbc;

  /** Creates a JDBC user account repository with the supplied JDBC. */
  public JdbcUserAccountRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public boolean hasSystemAdministrator() {
    Integer count =
        jdbc.queryForObject("select count(*) from users where system_admin", Integer.class);
    return count != null && count > 0;
  }

  @Override
  public void insert(
      UUID id,
      String username,
      String displayName,
      boolean systemAdministrator,
      Set<ActorRole> roles,
      String encodedHash) {
    try {
      jdbc.update(
          "insert into users (id, username, display_name, enabled, "
              + "system_admin) values (?, ?, ?, true, ?)",
          id,
          username,
          displayName,
          systemAdministrator);
    } catch (DuplicateKeyException error) {
      if (systemAdministrator) {
        throw error;
      }
      throw duplicateUsername();
    }
    jdbc.update(
        "insert into local_credentials (user_id, password_hash) values (?, ?)", id, encodedHash);
    for (ActorRole role : roles) {
      jdbc.update("insert into user_roles (user_id, role) values (?, ?)", id, role.name());
    }
  }

  @Override
  public QueryPage<AccountSummary> list(QueryPage.Request page) {
    return new JdbcPage(ACCOUNT_LIST)
        .read(
            jdbc,
            (rs, row) ->
                new AccountSummary(
                    rs.getObject("id", UUID.class),
                    rs.getString("username"),
                    rs.getString("display_name"),
                    rs.getBoolean("enabled"),
                    rs.getBoolean("system_admin"),
                    Arrays.stream((String[]) rs.getArray("roles").getArray())
                        .map(ActorRole::valueOf)
                        .toList()),
            "u.username, u.id",
            page);
  }

  @Override
  public Optional<AccountState> lockAccount(UUID id) {
    return jdbc
        .query(
            "select enabled, system_admin from users where id = ? for update",
            (rs, row) -> new AccountState(rs.getBoolean("enabled"), rs.getBoolean("system_admin")),
            id)
        .stream()
        .findFirst();
  }

  @Override
  public Optional<OutstandingWork> deactivationBlocker(UUID id) {
    return Optional.ofNullable(
            jdbc.queryForObject("select account_deactivation_blocker(?)", String.class, id))
        .map(OutstandingWork::valueOf);
  }

  @Override
  public void deactivate(UUID id) {
    jdbc.update("update users set enabled = false where id = ?", id);
  }

  @Override
  public Optional<String> lockCredentialHash(UUID userId) {
    return jdbc
        .query(
            "select password_hash from local_credentials where user_id = ? for update",
            (rs, row) -> rs.getString("password_hash"),
            userId)
        .stream()
        .findFirst();
  }

  @Override
  public void updateCredentials(UUID userId, String username, String encodedHash) {
    try {
      jdbc.update("update users set username = ? where id = ?", username, userId);
    } catch (DuplicateKeyException error) {
      throw duplicateUsername();
    }
    jdbc.update(
        "update local_credentials set password_hash = ?, updated_at = now() where user_id = ?",
        encodedHash,
        userId);
  }

  private UserAdministrationException duplicateUsername() {
    return new UserAdministrationException(
        UserAdministrationException.Kind.DUPLICATE_USERNAME, "Username is already in use");
  }
}
