package com.seasonplan.identity.adapter.out.spring;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import java.util.Set;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Supplies security current actor to callers. */
@Component
public class SecurityCurrentActorProvider implements CurrentActorProvider {
  @Override
  public CurrentActor currentActor() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || authentication instanceof AnonymousAuthenticationToken
        || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof LocalUserDetails user)) {
      throw new org.springframework.security.access.AccessDeniedException(
          "authenticated user is required");
    }
    return new CurrentActor(
        user.userId(), user.username(), Set.copyOf(user.roles()), user.systemAdministrator());
  }
}
