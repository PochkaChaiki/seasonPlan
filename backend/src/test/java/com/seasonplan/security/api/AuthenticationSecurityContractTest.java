package com.seasonplan.security.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.bootstrap.SecurityConfiguration;
import com.seasonplan.identity.adapter.in.web.AuthController;
import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.adapter.out.spring.SecurityCurrentActorProvider;
import com.seasonplan.identity.api.LocalUserAdministration;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = AuthController.class)
@Import({SecurityConfiguration.class, SecurityCurrentActorProvider.class})
class AuthenticationSecurityContractTest {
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

  @Autowired private MockMvc mvc;

  @MockBean private UserDetailsService userDetailsService;

  @Autowired private ObjectMapper objectMapper;

  @MockBean private LocalUserAdministration userAdministrationService;

  @Test
  void businessRoutesAreJson401AndActorHeadersCannotAuthenticate() throws Exception {
    mvc.perform(
            get("/season-plans")
                .header("X-Actor-Id", "00000000-0000-0000-0000-000000000001")
                .header("X-Actor-Role", "FAIRY_PLANNER"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  @Test
  void csrfLoginAndMeUseServerSession() throws Exception {
    given(userDetailsService.loadUserByUsername("planner"))
        .willReturn(
            new LocalUserDetails(
                java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "planner",
                "Planner",
                "{noop}secret",
                true,
                java.util.Set.of(com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER)));

    MvcResult csrfResult =
        mvc.perform(get("/auth/csrf"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.headerName").value("X-XSRF-TOKEN"))
            .andExpect(jsonPath("$.token").isNotEmpty())
            .andExpect(cookie().path("XSRF-TOKEN", "/"))
            .andExpect(cookie().httpOnly("XSRF-TOKEN", false))
            .andReturn();
    Cookie csrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
    assertThat(csrfCookie).isNotNull();
    assertThat(csrfCookie.getValue()).isNotBlank();
    assertThat(csrfCookie.getAttribute("SameSite")).isEqualTo("Lax");
    String token =
        objectMapper.readTree(csrfResult.getResponse().getContentAsString()).get("token").asText();

    mvc.perform(
            post("/auth/login")
                .cookie(csrfCookie)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("username", "planner")
                .param("password", "secret"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

    MvcResult loginResult =
        mvc.perform(
                post("/auth/login")
                    .cookie(csrfCookie)
                    .header("X-XSRF-TOKEN", token)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .param("username", "planner")
                    .param("password", "secret"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.username").value("planner"))
            .andExpect(jsonPath("$.password").doesNotExist())
            .andReturn();
    MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
    assertThat(session).isNotNull();
    mvc.perform(get("/auth/me").session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("00000000-0000-0000-0000-000000000001"))
        .andExpect(jsonPath("$.username").value("planner"))
        .andExpect(jsonPath("$.roles[0]").value("FAIRY_PLANNER"))
        .andExpect(jsonPath("$.password").doesNotExist());

    MvcResult refreshedCsrf =
        mvc.perform(get("/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
    String refreshedToken =
        objectMapper
            .readTree(refreshedCsrf.getResponse().getContentAsString())
            .get("token")
            .asText();
    mvc.perform(
            post("/auth/logout")
                .session(session)
                .cookie(refreshedCsrf.getResponse().getCookie("XSRF-TOKEN"))
                .header("X-XSRF-TOKEN", refreshedToken))
        .andExpect(status().isNoContent());
    assertThat(session.isInvalid()).isTrue();
    mvc.perform(get("/auth/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void loginResponseDoesNotExposeCredentialsAndIncludesAdministratorFlag() throws Exception {
    given(userDetailsService.loadUserByUsername("admin"))
        .willReturn(
            new LocalUserDetails(
                java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "admin",
                "Administrator",
                "{noop}secret",
                true,
                true,
                java.util.Set.of()));

    mvc.perform(
            post("/auth/login")
                .with(csrf())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("username", "admin")
                .param("password", "secret"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.displayName").value("Administrator"))
        .andExpect(jsonPath("$.administrator").value(true))
        .andExpect(jsonPath("$.password").doesNotExist());
  }
}
