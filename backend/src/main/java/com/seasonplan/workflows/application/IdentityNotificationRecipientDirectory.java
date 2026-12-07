package com.seasonplan.workflows.application;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.RecipientDirectory;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.notification.api.NotificationRecipientDirectory;

import java.util.Set;
import java.util.UUID;

public final class IdentityNotificationRecipientDirectory implements NotificationRecipientDirectory {
    private final RecipientDirectory roles;
    private final UserReferenceQueries users;

    public IdentityNotificationRecipientDirectory(RecipientDirectory roles, UserReferenceQueries users) {
        this.roles = roles;
        this.users = users;
    }

    @Override public Set<UUID> resolve(String intent) {
        ActorRole role;
        try {
            role = ActorRole.valueOf(intent);
        } catch (IllegalArgumentException notARole) {
            return resolveUser(intent);
        }
        return roles.activeUsersForRole(role);
    }

    private Set<UUID> resolveUser(String intent) {
        UUID userId;
        try {
            userId = UUID.fromString(intent);
        } catch (IllegalArgumentException notAUserId) {
            return Set.of();
        }
        return userId.toString().equalsIgnoreCase(intent) && isActive(userId) ? Set.of(userId) : Set.of();
    }

    @Override public boolean isActive(UUID userId) {
        return users.findActiveUser(userId).isPresent();
    }
}
