package com.seasonplan.identity.adapter.in.web;

import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.LocalUserAdministration;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for auth. */
@RestController
@RequestMapping("/auth")
public class AuthController {
  private final CurrentActorProvider actorProvider;
  private final LocalUserAdministration userAdministrationService;

  /**
   * Creates an auth controller from the supplied actor provider and user administration service.
   */
  public AuthController(
      CurrentActorProvider actorProvider, LocalUserAdministration userAdministrationService) {
    this.actorProvider = actorProvider;
    this.userAdministrationService = userAdministrationService;
  }

  /** Returns the CSRF. */
  @GetMapping("/csrf")
  public Map<String, String> csrf(@RequestAttribute("_csrf") CsrfToken token) {
    return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
  }

  /** Returns the account and roles associated with the current session. */
  @GetMapping("/me")
  public UserResponse me(@AuthenticationPrincipal LocalUserDetails user) {
    return UserResponse.from(
        actorProvider.currentActor(), user.displayName(), user.systemAdministrator());
  }

  /** Updates the own credentials. */
  @org.springframework.web.bind.annotation.PutMapping("/me/credentials")
  public ResponseEntity<Void> updateOwnCredentials(
      @org.springframework.web.bind.annotation.RequestBody CredentialChangeRequest request,
      HttpServletRequest httpRequest) {
    userAdministrationService.updateOwnCredentials(
        actorProvider.currentActor(),
        new LocalUserAdministration.CredentialChangeCommand(
            request.currentPassword(), request.username(), request.newPassword()));
    var session = httpRequest.getSession(false);
    if (session != null) {
      session.invalidate();
    }
    return ResponseEntity.noContent().build();
  }

  record UserResponse(
      java.util.UUID id,
      String username,
      String displayName,
      java.util.Set<?> roles,
      boolean administrator) {
    static UserResponse from(CurrentActor actor, String displayName, boolean administrator) {
      return new UserResponse(
          actor.userId(), actor.username(), displayName, actor.roles(), administrator);
    }
  }

  record CredentialChangeRequest(String currentPassword, String username, String newPassword) {}
}
