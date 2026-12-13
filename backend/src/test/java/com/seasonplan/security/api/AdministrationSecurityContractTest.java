package com.seasonplan.security.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.verify;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.bootstrap.SecurityConfiguration;
import com.seasonplan.identity.adapter.in.web.AdminUserController;
import com.seasonplan.identity.adapter.in.web.AuthController;
import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.LocalUserAdministration;
import com.seasonplan.identity.api.UserAdministrationException;
import com.seasonplan.identity.domain.ManagedUser;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {AuthController.class, AdminUserController.class})
@Import(SecurityConfiguration.class)
class AdministrationSecurityContractTest {
  @MockBean com.seasonplan.identity.api.UserReferenceQueries activeAccounts;

  @org.junit.jupiter.api.BeforeEach
  void stubActiveSessionDirectory() {
    org.mockito.Mockito.when(
            activeAccounts.findActiveUser(org.mockito.ArgumentMatchers.any(java.util.UUID.class)))
        .thenAnswer(
            request ->
                java.util.Optional.of(
                    new com.seasonplan.identity.api.UserReferenceQueries.UserReference(
                        request.getArgument(0), "Test Account")));
  }

  private static final LocalUserDetails ADMIN =
      new LocalUserDetails(
          UUID.fromString("00000000-0000-0000-0000-000000000001"),
          "admin",
          "Administrator",
          "{noop}password",
          true,
          true,
          Set.of());

  private static final CurrentActor ADMIN_ACTOR =
      new CurrentActor(ADMIN.userId(), ADMIN.username(), Set.of(), true);

  @org.junit.jupiter.api.BeforeEach
  void actor() {
    willReturn(ADMIN_ACTOR).given(currentActorProvider).currentActor();
  }

  @Autowired private MockMvc mvc;

  @MockBean private UserDetailsService userDetailsService;

  @MockBean private CurrentActorProvider currentActorProvider;

  @MockBean private LocalUserAdministration users;

  @Test
  void adminCanCreateAUserButOrdinaryAndAnonymousCallersCannot() throws Exception {
    willReturn(
            new ManagedUser(
                UUID.fromString("00000000-0000-0000-0000-000000000002"),
                "planner",
                "Planner",
                true,
                Set.of(ActorRole.FAIRY_PLANNER)))
        .given(users)
        .createUser(any(), any());

    String body =
        """
                {"username":" Planner ","displayName":"Planner","password":"long-safe-password","roles":["FAIRY_PLANNER"]}
                """;

    mvc.perform(
            post("/admin/users").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isUnauthorized());

    mvc.perform(
            post("/admin/users")
                .with(
                    user("ordinary").authorities(new SimpleGrantedAuthority("ROLE_FAIRY_PLANNER")))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isForbidden());

    mvc.perform(
            post("/admin/users")
                .with(user(ADMIN))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isCreated())
        .andExpect(
            header()
                .string(
                    "Location",
                    "http://localhost/admin/users/00000000-0000-0000-0000-000000000002"))
        .andExpect(jsonPath("$.username").value("planner"))
        .andExpect(jsonPath("$.password").doesNotExist());

    verify(users).createUser(org.mockito.ArgumentMatchers.eq(ADMIN_ACTOR), any());
  }

  @Test
  void rejectsInvalidUserPayloadBeforeItCanReachTheService() throws Exception {
    mvc.perform(
            post("/admin/users")
                .with(user(ADMIN))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"username\":\"bad space\",\"displayName\":\" \",\"password\":\"short\",\"roles\":[]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    org.mockito.Mockito.verifyNoInteractions(users);
  }

  @Test
  void authenticatedUserCanChangeOnlyOwnCredentialsAndTheirSessionIsInvalidated() throws Exception {
    org.springframework.mock.web.MockHttpSession session =
        new org.springframework.mock.web.MockHttpSession();

    mvc.perform(
            put("/auth/me/credentials")
                .with(user(ADMIN))
                .with(csrf())
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\"current-password\",\"username\":\"new-admin\",\"newPassword\":\"new-long-password\",\"userId\":\"00000000-0000-0000-0000-000000000099\"}"))
        .andExpect(status().isNoContent());

    assertThat(session.isInvalid()).isTrue();
    verify(users).updateOwnCredentials(org.mockito.ArgumentMatchers.eq(ADMIN_ACTOR), any());
  }

  @Test
  void wrongCurrentPasswordReturnsASafeErrorAndKeepsTheSession() throws Exception {
    org.springframework.mock.web.MockHttpSession session =
        new org.springframework.mock.web.MockHttpSession();
    willThrow(
            new UserAdministrationException(
                UserAdministrationException.Kind.INVALID_CURRENT_PASSWORD,
                "Current password is incorrect"))
        .given(users)
        .updateOwnCredentials(org.mockito.ArgumentMatchers.eq(ADMIN_ACTOR), any());

    mvc.perform(
            put("/auth/me/credentials")
                .with(user(ADMIN))
                .with(csrf())
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\"wrong-password\",\"username\":\"admin\",\"newPassword\":\"new-long-password\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));

    assertThat(session.isInvalid()).isFalse();
  }
}
