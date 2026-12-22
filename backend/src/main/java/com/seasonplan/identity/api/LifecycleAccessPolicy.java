package com.seasonplan.identity.api;

import com.seasonplan.identity.domain.LifecycleAuthorizationPolicy;

/**
 * Public identity decision contract. Callers supply scalar ownership facts, never owner aggregates.
 */
public final class LifecycleAccessPolicy {
  private LifecycleAccessPolicy() {}

  /** Checks the role and permission before allowing the operation. */
  public static void require(ActorRole role, LifecyclePermission permission) {
    LifecycleAuthorizationPolicy.require(role, permission);
  }

  /** Selects a role of the authenticated actor that grants the permission. */
  public static ActorRole roleFor(CurrentActor actor, LifecyclePermission permission) {
    return LifecycleAuthorizationPolicy.roleFor(actor, permission);
  }

  /** Checks the draft owner before allowing the operation. */
  public static void requireDraftOwner(ActorRole role, String actorId, String creatorId) {
    LifecycleAuthorizationPolicy.requireDraftOwner(role, actorId, creatorId);
  }

  /** Checks the review history before allowing the operation. */
  public static void requireReviewHistory(CurrentActor actor, String creatorId) {
    LifecycleAuthorizationPolicy.requireReviewHistory(actor, creatorId);
  }

  /** Null means all plans; otherwise restrict the query to this creator. */
  public static String planReadCreator(CurrentActor actor) {
    requireReviewHistory(actor, actor.userId().toString());
    return actor.roles().contains(ActorRole.CHIEF_GUARDIAN) ? null : actor.userId().toString();
  }

  /** Checks the report owner before allowing the operation. */
  public static void requireReportOwner(ActorRole role, String actorId, String creatorId) {
    LifecycleAuthorizationPolicy.requireReportOwner(role, actorId, creatorId);
  }

  /** Checks the correction owner before allowing the operation. */
  public static void requireCorrectionOwner(ActorRole role, String actorId, String ownerId) {
    LifecycleAuthorizationPolicy.requireCorrectionOwner(role, actorId, ownerId);
  }
}
