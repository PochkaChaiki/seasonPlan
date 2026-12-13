package com.seasonplan.workflows.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.adapter.out.fake.InMemoryFairyAssignmentRepository;
import com.seasonplan.work.adapter.out.fake.InMemoryMagicTaskRepository;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkExecution;
import com.seasonplan.work.api.WorkPreparation;
import com.seasonplan.work.api.WorkQueries;
import com.seasonplan.work.api.WorkTaskQueries;
import com.seasonplan.work.application.WorkQueryService;
import com.seasonplan.work.application.WorkTaskQueryService;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.TaskPageRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ParticipantTaskReadTest {
  private final UUID plan = UUID.randomUUID();
  private final CurrentActor participant =
      new CurrentActor(
          UUID.randomUUID(),
          "account-name-is-not-participant",
          Set.of(ActorRole.FAIRY_PARTICIPANT));
  private final CurrentActorProvider actors = mock(CurrentActorProvider.class);
  private final UserReferenceQueries users = mock(UserReferenceQueries.class);
  private final SeasonBrowseQueries seasons = mock(SeasonBrowseQueries.class);
  private final ParticipantAccountLink links = mock(ParticipantAccountLink.class);
  private final InMemoryMagicTaskRepository taskStore = new InMemoryMagicTaskRepository();
  private final InMemoryFairyAssignmentRepository assignmentStore =
      new InMemoryFairyAssignmentRepository();
  private final WorkQueries work = new WorkQueryService(taskStore, assignmentStore);
  private final TaskPageRepository pages = mock(TaskPageRepository.class);
  private WorkTaskQueries queries;
  private PlanReadAccess access;
  private WorkTaskQueryController details;
  private BoundedReadController bounded;
  private LifecycleController lifecycle;

  @BeforeEach
  void setUp() {
    when(actors.currentActor()).thenReturn(participant);
    when(users.findActiveUser(participant.userId()))
        .thenReturn(Optional.of(mock(UserReferenceQueries.UserReference.class)));
    when(links.participantForAccount(participant.userId())).thenReturn(Optional.of("fairy-1"));
    when(seasons.getSummary(plan))
        .thenReturn(
            new SeasonBrowseQueries.Summary(
                plan, "season", SeasonPlanStatus.ACTIVE, "owner", "owner", null, null, 0));
    queries =
        new WorkTaskQueryService(work, mock(SeasonQueries.class), pages, seasons, links, users);
    access = new PlanReadAccess(actors, seasons, users);
    details = new WorkTaskQueryController(work, queries, access);
    bounded =
        new BoundedReadController(actors, users, seasons, queries, null, null, null, null, null);
    var preparation = mock(WorkPreparation.class);
    when(preparation.get(any())).thenAnswer(call -> work.get(call.getArgument(0)));
    when(preparation.assignmentsForTask(any()))
        .thenAnswer(call -> work.assignmentsForTask(call.getArgument(0)));
    lifecycle = new LifecycleController(null, null, preparation, actors, access, queries);
    when(pages.search(eq(plan), any(), any(), any(), any()))
        .thenAnswer(
            call -> {
              MagicTaskStatus status = call.getArgument(1);
              String talent = call.getArgument(2);
              String assignee = call.getArgument(3);
              QueryPage.Request request = call.getArgument(4);
              var matches =
                  work.tasksForPlan(plan).stream()
                      .sorted(Comparator.comparing(TaskFacts::title))
                      .filter(t -> status == null || t.status() == status)
                      .filter(t -> talent == null || t.requiredTalent().equals(talent))
                      .filter(
                          t ->
                              assignee == null
                                  || work.assignmentsForTask(t.id()).stream()
                                      .anyMatch(
                                          a ->
                                              a.fairyId().equals(assignee)
                                                  && a.status() != AssignmentStatus.SUPERSEDED))
                      .toList();
              return new QueryPage<>(
                  matches.stream().skip(request.offset()).limit(request.limit()).toList(),
                  matches.size() > request.offset() + request.limit());
            });
  }

  @Test
  void proposedAndConfirmedAssignmentsAllowOwnTaskDetail() {
    var proposed = task("proposed");
    assign(proposed, "fairy-1", AssignmentStatus.PROPOSED);
    var confirmed = task("confirmed");
    assign(confirmed, "fairy-1", AssignmentStatus.CONFIRMED);
    assertThat(details.detail(proposed.id())).isEqualTo(work.get(proposed.id()));
    assertThat(details.detail(confirmed.id())).isEqualTo(work.get(confirmed.id()));
  }

  @Test
  void discoveryFiltersByTrustedCurrentAssignmentsBeforePagination() {
    var unrelated = task("a-unrelated");
    assign(unrelated, "fairy-2", AssignmentStatus.CONFIRMED);
    var superseded = task("b-superseded");
    assign(superseded, "fairy-1", AssignmentStatus.SUPERSEDED);
    var first = task("c-first-own");
    assign(first, "fairy-1", AssignmentStatus.PROPOSED);
    var second = task("d-second-own");
    assign(second, "fairy-1", AssignmentStatus.CONFIRMED);
    var page = bounded.tasks(plan, null, null, null, 1, 0);
    assertThat(page.items()).extracting(TaskFacts::id).containsExactly(first.id());
    assertThat(page.hasMore()).isTrue();
    var next = bounded.tasks(plan, null, null, "fairy-1", 1, 1);
    assertThat(next.items()).extracting(TaskFacts::id).containsExactly(second.id());
    assertThat(next.hasMore()).isFalse();
    verify(pages).search(plan, null, null, "fairy-1", new QueryPage.Request(1, 0));
    verify(pages).search(plan, null, null, "fairy-1", new QueryPage.Request(1, 1));
  }

  @Test
  void unrelatedAndSupersededAssignmentsDoNotAllowDetail() {
    var unrelated = task("unrelated");
    assign(unrelated, "fairy-2", AssignmentStatus.PROPOSED);
    var superseded = task("superseded");
    assign(superseded, "fairy-1", AssignmentStatus.SUPERSEDED);
    assertThatThrownBy(() -> details.detail(unrelated.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> details.detail(superseded.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> lifecycle.listAssignments(unrelated.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> lifecycle.listAssignments(superseded.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void assignmentReadReturnsOnlyOwnCurrentRowsIncludingProposed() {
    var task = task("shared");
    var proposed = assign(task, "fairy-1", AssignmentStatus.PROPOSED);
    var confirmed = assign(task, "fairy-1", AssignmentStatus.CONFIRMED);
    assign(task, "fairy-1", AssignmentStatus.SUPERSEDED);
    assign(task, "fairy-2", AssignmentStatus.CONFIRMED);
    assertThat(lifecycle.listAssignments(task.id()))
        .extracting(FairyAssignmentResponse::id)
        .containsExactlyInAnyOrder(proposed.id(), confirmed.id());
  }

  @Test
  void callerCannotChooseAnotherParticipantOrUseAnAccountNameAsLink() {
    var task = task("own");
    assign(task, "fairy-1", AssignmentStatus.CONFIRMED);
    assertThatThrownBy(() -> bounded.tasks(plan, null, null, "fairy-2", 10, 0))
        .isInstanceOf(AccessDeniedForRoleException.class);
    when(links.participantForAccount(participant.userId())).thenReturn(Optional.empty());
    assertThatThrownBy(() -> details.detail(task.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> lifecycle.listAssignments(task.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> bounded.tasks(plan, null, null, "fairy-1", 10, 0))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(pages);
  }

  @Test
  void inactiveAccountCannotUseAnyParticipantReadEvenWithCurrentAssignments() {
    var task = task("own");
    assign(task, "fairy-1", AssignmentStatus.CONFIRMED);
    when(users.findActiveUser(participant.userId())).thenReturn(Optional.empty());
    assertThatThrownBy(() -> details.detail(task.id()))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(() -> lifecycle.listAssignments(task.id()))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(() -> bounded.tasks(plan, null, null, null, 10, 0))
        .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    // Owner entry points also recheck the active account, not just the HTTP adapter.
    assertThatThrownBy(() -> queries.participantTask(task.id(), participant))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> queries.participantAssignments(task.id(), participant))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(
            () ->
                queries.participantPage(
                    plan, null, null, null, new QueryPage.Request(10, 0), participant))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(links, pages);
  }

  @Test
  void supersedingTheLastOwnAssignmentRevokesDetailAndAssignmentReads() {
    var task = task("own");
    var assignment = assign(task, "fairy-1", AssignmentStatus.PROPOSED);
    assertThat(details.detail(task.id()).id()).isEqualTo(task.id());
    assignment.supersede();
    assertThatThrownBy(() -> details.detail(task.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> lifecycle.listAssignments(task.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThat(bounded.tasks(plan, null, null, null, 1, 0).items()).isEmpty();
  }

  @Test
  void nonParticipantCannotUseLinkedAccountToGainTaskReads() {
    var actor = new CurrentActor(participant.userId(), "account", Set.of(ActorRole.FAIRY_PLANNER));
    when(actors.currentActor()).thenReturn(actor);
    var task = task("own");
    assign(task, "fairy-1", AssignmentStatus.CONFIRMED);
    assertThatThrownBy(() -> details.detail(task.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> lifecycle.listAssignments(task.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> bounded.tasks(plan, null, null, null, 10, 0))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(links, pages);
  }

  @Test
  void participantScopeDoesNotGrantPlanListsRequiredWorkOrExecutionHistory() {
    var task = task("own");
    assign(task, "fairy-1", AssignmentStatus.CONFIRMED);
    var execution = mock(WorkExecution.class);
    var history = new WorkExecutionController(execution, actors, work, access);
    assertThatThrownBy(() -> history.history(task.id()))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> lifecycle.getPlan(plan))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> lifecycle.listTasks(plan))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> details.required(plan))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> details.search(plan, null, null, "fairy-1", 10, 0))
        .isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(execution, pages);
  }

  @Test
  void broaderRoleStillReadsOtherAssignmentsAndUnscopedTaskPagesWithoutLink() {
    when(actors.currentActor())
        .thenReturn(
            new CurrentActor(
                participant.userId(),
                "chief",
                Set.of(ActorRole.CHIEF_GUARDIAN, ActorRole.FAIRY_PARTICIPANT)));
    var task = task("others");
    var other = assign(task, "fairy-2", AssignmentStatus.SUPERSEDED);
    assertThat(details.detail(task.id()).id()).isEqualTo(task.id());
    assertThat(lifecycle.listAssignments(task.id()))
        .extracting(FairyAssignmentResponse::id)
        .containsExactly(other.id());
    assertThat(bounded.tasks(plan, null, null, null, 10, 0).items())
        .extracting(TaskFacts::id)
        .containsExactly(task.id());
    verify(pages).search(plan, null, null, null, new QueryPage.Request(10, 0));
    verifyNoInteractions(links);
  }

  @Test
  void statusAndTalentFiltersRemainBoundToTheLinkedParticipant() {
    var own = task("own");
    assign(own, "fairy-1", AssignmentStatus.PROPOSED);
    assertThat(bounded.tasks(plan, MagicTaskStatus.READY, null, null, 10, 0).items()).isEmpty();
    assertThat(bounded.tasks(plan, null, "other-talent", null, 10, 0).items()).isEmpty();
    assertThat(bounded.tasks(plan, MagicTaskStatus.TODO, "talent", null, 10, 0).items())
        .extracting(TaskFacts::id)
        .containsExactly(own.id());
    verify(pages)
        .search(plan, MagicTaskStatus.TODO, "talent", "fairy-1", new QueryPage.Request(10, 0));
  }

  private MagicTask task(String title) {
    var task =
        new MagicTask(
            title,
            "description",
            "talent",
            new TimeWindow(
                LocalDateTime.of(2026, 1, 1, 10, 0), LocalDateTime.of(2026, 1, 1, 11, 0)),
            MagicTaskStatus.TODO,
            "category");
    task.setId(UUID.randomUUID());
    task.setSeasonPlanId(plan);
    return taskStore.save(task, "owner");
  }

  private FairyAssignment assign(MagicTask task, String fairy, AssignmentStatus status) {
    var assignment =
        new FairyAssignment(UUID.randomUUID(), task.id(), fairy, "worker", "talent", status);
    return assignmentStore.save(assignment, "owner");
  }
}
