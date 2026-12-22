package com.seasonplan.identity.adapter.out.persistence;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.RecipientDirectory;
import com.seasonplan.identity.api.UserReferenceQueries;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the identity directory contract. */
@Repository
public class JdbcIdentityDirectory implements RecipientDirectory, UserReferenceQueries {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC identity directory with the supplied JDBC. */
  public JdbcIdentityDirectory(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Set<UUID> activeUsersForRole(ActorRole role) {
    return Set.copyOf(
        jdbc.query(
            """
            select u.id from user_roles r join users u on u.id = r.user_id
             where r.role = ? and u.enabled
            """,
            (rs, row) -> rs.getObject(1, UUID.class),
            role.name()));
  }

  @Override
  public Optional<UserReference> findActiveUser(UUID userId) {
    return jdbc
        .query(
            "select id, display_name from users where id = ? and enabled",
            (rs, row) -> new UserReference(rs.getObject(1, UUID.class), rs.getString(2)),
            userId)
        .stream()
        .findFirst();
  }
}
