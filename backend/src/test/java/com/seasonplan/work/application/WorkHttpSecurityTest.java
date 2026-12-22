package com.seasonplan.work.application;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.seasonplan.bootstrap.SecurityConfiguration;
import com.seasonplan.identity.adapter.out.spring.LocalUserDetails;
import com.seasonplan.identity.adapter.out.spring.SecurityCurrentActorProvider;
import com.seasonplan.work.api.AssignmentParticipation;
import com.seasonplan.work.api.WorkExecution;
import com.seasonplan.workflows.adapter.in.web.AssignmentParticipationController;
import com.seasonplan.workflows.adapter.in.web.WorkExecutionController;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({AssignmentParticipationController.class, WorkExecutionController.class})
@Import({SecurityConfiguration.class, SecurityCurrentActorProvider.class})
class WorkHttpSecurityTest {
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

  @Autowired MockMvc mvc;
  @MockBean UserDetailsService users;
  @MockBean AssignmentParticipation participation;
  @MockBean WorkExecution execution;
  @MockBean com.seasonplan.workflows.adapter.in.web.PlanReadAccess readAccess;
  @MockBean com.seasonplan.work.api.WorkQueries tasks;

  @Test
  void confirmationRequiresSessionAndCsrfAndPassesTrustedIdentity() throws Exception {
    UUID task = UUID.randomUUID();
    UUID assignment = UUID.randomUUID();
    String route = "/tasks/{task}/assignments/{assignment}/confirm";
    mvc.perform(post(route, task, assignment).with(csrf())).andExpect(status().isUnauthorized());
    var principal =
        new LocalUserDetails(
            UUID.randomUUID(),
            "participant",
            "Participant",
            "hash",
            true,
            false,
            Set.of(com.seasonplan.identity.api.ActorRole.FAIRY_PARTICIPANT));
    mvc.perform(post(route, task, assignment).with(user(principal)))
        .andExpect(status().isForbidden());
    when(participation.confirm(eq(task), eq(assignment), any()))
        .thenThrow(new com.seasonplan.identity.api.AccessDeniedForRoleException("unlinked"));
    mvc.perform(
            post(route, task, assignment)
                .with(user(principal))
                .with(csrf())
                .header("X-Actor-Id", "forged"))
        .andExpect(status().isForbidden());
    verify(participation)
        .confirm(eq(task), eq(assignment), argThat(a -> a.userId().equals(principal.userId())));
  }
}
