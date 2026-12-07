package com.seasonplan.reporting.application;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;

import java.util.UUID;
import java.util.function.Supplier;

final class ReportAccess {
    private ReportAccess() { }

    static void require(CurrentActor actor, Supplier<String> storedCreator) {
        var role = LifecycleAccessPolicy.roleFor(actor, LifecyclePermission.GENERATE_REPORT);
        requireOwner(role, actor, storedCreator.get());
    }

    static void requireOwner(ActorRole role, CurrentActor actor, String creator) {
        UUID account = creatorAccount(creator);
        if (account != null) {
            LifecycleAccessPolicy.requireReportOwner(role, actor.userId().toString(), account.toString());
        } else {
            LifecycleAccessPolicy.requireReportOwner(role, actor.username(), creator);
        }
    }

    // Noncanonical identifiers are legacy usernames, not alternate spellings of account UUIDs.
    private static UUID creatorAccount(String value) {
        try {
            UUID id = UUID.fromString(value);
            return id.toString().equalsIgnoreCase(value) ? id : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
