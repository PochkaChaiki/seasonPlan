package com.seasonplan.workflows.application;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.RecipientDirectory;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.notification.api.NotificationRecipientDirectory;
import java.util.Set;
import java.util.UUID;

/** Resolves references to identity notification recipient. */
public final class IdentityNotificationRecipientDirectory
    implements NotificationRecipientDirectory {
  private final RecipientDirectory roles;
  private final UserReferenceQueries users;

  /** Creates an identity notification recipient directory from the supplied roles and users. */
  public IdentityNotificationRecipientDirectory(
      RecipientDirectory roles, UserReferenceQueries users) {
    this.roles = roles;
    this.users = users;
  }

  @Override
  public Set<UUID> resolve(String intent) {
    ActorRole role;
    try {
      role = ActorRole.valueOf(intent);
    } catch (IllegalArgumentException invalidRole) {
      return resolveUser(intent);
    }
    return roles.activeUsersForRole(role);
  }

  private Set<UUID> resolveUser(String intent) {
    UUID userId;
    try {
      userId = UUID.fromString(intent);
    } catch (IllegalArgumentException invalidUserId) {
      return Set.of();
    }
    return userId.toString().equalsIgnoreCase(intent) && isActive(userId)
        ? Set.of(userId)
        : Set.of();
  }

  @Override
  public boolean isActive(UUID userId) {
    return users.findActiveUser(userId).isPresent();
  }
}
