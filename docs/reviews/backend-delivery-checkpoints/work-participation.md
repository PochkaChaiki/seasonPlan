# Work participation delivery

## Result

Implemented the assigned work participation/replanning/execution slice. Independent review remains required. This is not a claim that the complete UC-1–UC-5 backend mission is finished.

Public immutable owner contracts: AssignmentParticipation, AssignmentReplanning, ParticipantQueries, ParticipantProvisioning, WorkTaskQueries, WorkExecution. Existing WorkPreparation/WorkQueries and legacy preparation JSON remain compatible.

Implemented additive authenticated routes:
- POST /tasks/{taskId}/assignments/{assignmentId}/confirm
- POST /tasks/{taskId}/assignments/{assignmentId}/replace
- GET/POST /work-participants; GET /work-participants/{id}
- POST/GET /tasks/{taskId}/execution
- GET /tasks/{id}
- GET /season-plans/{id}/task-search
- GET /season-plans/{id}/required-work

Controllers use CurrentActorProvider, not caller actor fields. Confirmation requires a participant access role AND trusted provisioned account linkage. It locks the season then participant scope, checks talent/conflicts/terminal state, persists confirmation/evidence and appends audit atomically. Legacy coordinator confirmation remains as instructed.

Replacement follows the supervisor-approved SUPERSEDED model. It preserves old subject/role/talent/confirmation, creates a PROPOSED replacement, and records an immutable old→new link. Both participants are locked in sorted order after the season lock. Same operation/payload/actor replays the original link; changed replay fails. Generic history retains superseded rows, but active scheduling/readiness excludes them. No automatic confirmation or season demotion. Prior ritual snapshots are unchanged.

Execution records actual session actor, server recording time, provenance, policy version and observed confirmed-assignment snapshots. These snapshots are observations, not claims that every assigned person performed the task. START/RESULT/COMPLETE and operation replay are durable. RESULT requires actual details. COMPLETE does not require a narrative or an invented earlier START. Existing PATCH completion guards remain; historical COMPLETED tasks do not need fabricated new result records. Missing required categories are projected as incomplete.

Required owner ports: ParticipantAccountLink; AssignmentReplacementRepository/Policy; ParticipantProvisionRepository/Policy; WorkExecutionRepository/Policy; existing task/assignment repositories; SeasonQueries; CommandTransaction; AuditTrail; Clock. Pure availability, replacement/replay, execution-event and completion-projection rules are in work/domain. JDBC repositories stay owner-private. Bootstrap injects all ports.

Replacement, provisioning and new execution authority use versioned policy ports. Without an approved implementation registered as a Spring bean, explicit unavailable adapters return HTTP503 WORK_POLICY_UNAVAILABLE with the policy name. No permission/formula/recovery matrix was invented. Test policies are not production defaults.

## Migrations

001–018 are unchanged. The resumed 019/020 files were preserved. Forward migrations:
- 019: account linkage, self-confirmation evidence, audit action, grants/immutability.
- 020: participant/talent/availability facts, SUPERSEDED, current-assignment uniqueness, replacement links/same-task validation.
- 021: immutable execution events, operation identity, unique START/COMPLETE and history index.
- 022: confirmed subject/role/talent/status protection and linked confirmation validation.
- 023: participant provisioning evidence and narrow runtime select/insert grants.
- 024: confirmed/superseded history cannot be deleted/truncated, including legacy unknown timestamps.
- 025: immutable execution participant snapshots with assignment/task/subject validation.
- 026: snapshots must be inserted in the original event transaction; later additions fail. No historical transaction evidence is backfilled.

Evidence tables deny runtime update/delete/truncate. Explicit grants cover all new tables; no new sequences. Ordinary DB protections do not constrain a superuser.

## Actual RED/GREEN evidence

All Maven runs used Windows PowerShell, the actual seasonplan-backend:latest Docker image, X:\projects\seasonPlan→/workspace, C:\Users\pochk\.m2→/root/.m2, Docker socket binding, TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal, DOCKER_API_VERSION=1.44, cwd /workspace/backend and `mvn -B "-Dapi.version=1.44"`. Focused runs added `"-Dtest=SELECTION" test`; whole runs used `clean verify`. One Maven runner at a time. Docker java -version independently reported Temurin17.0.17+10. JVM stderr warnings rendered by PowerShell were not counted as build failures.

Executed cycles, with actual test selections:
1. AssignmentParticipationServiceTest RED: missing ports/service. Initial fixture also lacked CommandTransaction.create; fixed fixture and reran expected RED. GREEN with FairyAssignmentConfirmationTest: 2 tests. The retained primitive confirmation RED was not repeated.
2. PostgresExecutionRepositoriesTest#selfConfirmationPersistsTrustedActorAndReplayKeepsOriginalEvidence RED: missing bean. Wiring attempt exposed final @Repository/CGLIB error; removed final. Combined HTTP/application/PostgreSQL GREEN: 3 tests.
3. AssignmentParticipationControllerTest RED for each missing confirmation/replacement/execution/provision/query controller before adding it. Resume run reached behavioral RED for preparation accepting SUPERSEDED; fixed domain guard. Controller/domain/policy GREEN: 6 tests at that checkpoint.
4. AssignmentReplacementTest RED missing supersede; GREEN with retained confirmation test: 2 tests. AssignmentReplacementServiceTest RED missing policy/value; GREEN: 2 tests.
5. PostgresExecutionRepositoriesTest#replacementPersistsHistoryAndRejectsChangedReplay RED missing contracts/service; GREEN real PostgreSQL. Later expanded with concurrent replay, audit rollback and readiness exclusion.
6. PostgresExecutionRepositoriesTest#executionRecordsRealFactsAndCompletionWithoutMandatoryNarrative RED missing execution API/service; GREEN real PostgreSQL. Expanded with START/RESULT validation, replay mismatch, atomic rollback and participant snapshot evidence.
7. Confirmation tampering assertion RED because confirmed talent could change; migration022 made combined HTTP/PostgreSQL run GREEN: 4 tests.
8. PostgresExecutionRepositoriesTest#provisionedDirectoryKeepsTrustedLinkAndNoRoleDerivedTalent RED missing API/service; GREEN real PostgreSQL.
9. WorkCompletionRulesTest and AssignmentParticipationControllerTest RED missing projection/provision controller; GREEN: 5 tests.
10. PostgresExecutionRepositoriesTest#taskQueriesProjectMissingRequiredCategoriesAndKeepHistoricalCompletion RED missing query API; combined PostgreSQL/architecture/database GREEN: 48 tests.
11. Expanded race/rollback/runtime/source-guard run GREEN: 61 tests, no skips. Included CapabilityDependencyTest, OwnerQueryBoundaryTest, ImmutableCommandContractTest and RuntimeDatabasePrivilegesTest.
12. AssignmentParticipationControllerTest#unavailableExecutionPolicyReturnsStableUnavailableCode behavioral RED (400 instead of503); added specific unavailable exception/advice. Full run passed that test but exposed a composition fixture missing new work ports: 583 tests, 1 failure. PollenServiceCompositionTest received only missing mock-port registrations; assertions retained.
13. PostgresExecutionRepositoriesTest#legacyConfirmedAssignmentCannotBeDeletedWithoutNewHistory RED for deletion; forward024 fixes it. WorkRequestValidationTest RED for NullPointerException instead of domain validation; fixed command validation.
14. Whole `clean verify` GREEN: 586 tests, zero failures/errors/skips, 5m22s, packaged JAR.
15. Execution snapshot accessor first had compile RED; implemented actual snapshots. PostgresExecutionRepositoriesTest#executionParticipantSnapshotCannotBeExtendedAfterCommandCommit then had behavioral RED for post-commit additions; forward026 seals them.
16. Whole `clean verify` GREEN: **587 tests, zero failures/errors/skips**, 5m16s, packaged JAR, finished 2026-11-24 18:21:11Z.
17. Final small pagination correction: ParticipantQueryValidationTest RED for IllegalArgumentException instead of domain validation. One-line correction; `-Dtest=ParticipantQueryValidationTest,AssignmentParticipationControllerTest,WorkRequestValidationTest` GREEN: **8 tests, zero failures/errors/skips**, 1m36s, finished18:25:25Z. Whole suite was not rerun after this final one-line correction/new test. These results are distinct evidence, not a fabricated 588-test full run.

## Limits and next step

- Independent review is required. No release acceptance is claimed.
- Approved assignment-replacement, participant-provision and work-execution policy versions remain unconfigured; new dangerous operations fail closed.
- Provisioning supplies minimal operational facts and optional account linkage. No screens or unapproved schedule-edit/recovery process were added.
- Task search filters detached owner facts in memory. Output is bounded; database-scale paging/performance is not proven. No load/FreeBSD rollout proof.
- No external provider/client capability was added or claimed. Existing pollen durability paths were not changed.
- Deadline notification producers/schedulers, reporting runtime assembly and other owner phases remain unfinished in ARCH. This report covers the work slice only.
- User edits in .gitignore, Obsidian workspace, TestPlan, scripts and ALL diagram/VPP/preview paths were preserved and not modified by this worker. ARCH already had parent edits; this worker changed the work inventory row and added §14.5.
- No .env reads, staging, commits or pushes. Changed paths/check results are appended below.

Recommended next step: independent review of this slice, then continue remaining capability phases.

## Changed code/ARCH paths

- ARCH.md
- backend/src/main/java/com/seasonplan/audit/api/AuditAction.java
- backend/src/main/java/com/seasonplan/bootstrap/LifecycleConfiguration.java
- backend/src/main/java/com/seasonplan/work/adapter/out/persistence/JdbcAssignmentReplacementRepository.java
- backend/src/main/java/com/seasonplan/work/adapter/out/persistence/JdbcParticipantAccountLink.java
- backend/src/main/java/com/seasonplan/work/adapter/out/persistence/JdbcParticipantProvisionRepository.java
- backend/src/main/java/com/seasonplan/work/adapter/out/persistence/JdbcParticipantQueries.java
- backend/src/main/java/com/seasonplan/work/adapter/out/persistence/JdbcWorkExecutionRepository.java
- backend/src/main/java/com/seasonplan/work/api/AssignmentParticipation.java
- backend/src/main/java/com/seasonplan/work/api/AssignmentReplanning.java
- backend/src/main/java/com/seasonplan/work/api/ExecutionFacts.java
- backend/src/main/java/com/seasonplan/work/api/ExecutionKind.java
- backend/src/main/java/com/seasonplan/work/api/ExecutionRequest.java
- backend/src/main/java/com/seasonplan/work/api/ParticipantFacts.java
- backend/src/main/java/com/seasonplan/work/api/ParticipantProvisioning.java
- backend/src/main/java/com/seasonplan/work/api/ParticipantQueries.java
- backend/src/main/java/com/seasonplan/work/api/ReplacementFacts.java
- backend/src/main/java/com/seasonplan/work/api/ReplacementRequest.java
- backend/src/main/java/com/seasonplan/work/api/RequiredWorkFacts.java
- backend/src/main/java/com/seasonplan/work/api/WorkExecution.java
- backend/src/main/java/com/seasonplan/work/api/WorkPolicyUnavailableException.java
- backend/src/main/java/com/seasonplan/work/api/WorkTaskQueries.java
- backend/src/main/java/com/seasonplan/work/application/AssignmentParticipationService.java
- backend/src/main/java/com/seasonplan/work/application/AssignmentReplanningService.java
- backend/src/main/java/com/seasonplan/work/application/ParticipantProvisionService.java
- backend/src/main/java/com/seasonplan/work/application/UnavailableAssignmentReplacementPolicy.java
- backend/src/main/java/com/seasonplan/work/application/UnavailableParticipantProvisionPolicy.java
- backend/src/main/java/com/seasonplan/work/application/UnavailableWorkExecutionPolicy.java
- backend/src/main/java/com/seasonplan/work/application/WorkExecutionService.java
- backend/src/main/java/com/seasonplan/work/application/WorkTaskQueryService.java
- backend/src/main/java/com/seasonplan/work/application/port/AssignmentReplacementPolicy.java
- backend/src/main/java/com/seasonplan/work/application/port/AssignmentReplacementRepository.java
- backend/src/main/java/com/seasonplan/work/application/port/ParticipantAccountLink.java
- backend/src/main/java/com/seasonplan/work/application/port/ParticipantProvisionPolicy.java
- backend/src/main/java/com/seasonplan/work/application/port/ParticipantProvisionRepository.java
- backend/src/main/java/com/seasonplan/work/application/port/WorkExecutionPolicy.java
- backend/src/main/java/com/seasonplan/work/application/port/WorkExecutionRepository.java
- backend/src/main/java/com/seasonplan/work/domain/AssignmentReplacementRules.java
- backend/src/main/java/com/seasonplan/work/domain/AssignmentStatus.java
- backend/src/main/java/com/seasonplan/work/domain/FairyAssignment.java
- backend/src/main/java/com/seasonplan/work/domain/ParticipantRules.java
- backend/src/main/java/com/seasonplan/work/domain/TaskPreparationPolicy.java
- backend/src/main/java/com/seasonplan/work/domain/WorkCompletionRules.java
- backend/src/main/java/com/seasonplan/work/domain/WorkExecutionRules.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/AssignmentParticipationController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/AssignmentReplanningController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleExceptionHandler.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/ParticipantProvisionController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/WorkExecutionController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/WorkTaskQueryController.java
- backend/src/main/resources/db/changelog/changes/019-work-participation.sql
- backend/src/main/resources/db/changelog/changes/020-work-replacement.sql
- backend/src/main/resources/db/changelog/changes/021-work-execution.sql
- backend/src/main/resources/db/changelog/changes/022-work-evidence-subject.sql
- backend/src/main/resources/db/changelog/changes/023-work-provisioning.sql
- backend/src/main/resources/db/changelog/changes/024-work-assignment-history.sql
- backend/src/main/resources/db/changelog/changes/025-work-execution-participants.sql
- backend/src/main/resources/db/changelog/changes/026-work-execution-snapshot-seal.sql
- backend/src/main/resources/db/changelog/db.changelog-master.yaml
- backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java
- backend/src/test/java/com/seasonplan/lifecycle/config/PollenServiceCompositionTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java
- backend/src/test/java/com/seasonplan/work/application/AssignmentParticipationControllerTest.java
- backend/src/test/java/com/seasonplan/work/application/AssignmentParticipationServiceTest.java
- backend/src/test/java/com/seasonplan/work/application/AssignmentReplacementServiceTest.java
- backend/src/test/java/com/seasonplan/work/application/ParticipantQueryValidationTest.java
- backend/src/test/java/com/seasonplan/work/application/WorkHttpSecurityTest.java
- backend/src/test/java/com/seasonplan/work/application/WorkRequestValidationTest.java
- backend/src/test/java/com/seasonplan/work/domain/AssignmentReplacementTest.java
- backend/src/test/java/com/seasonplan/work/domain/FairyAssignmentConfirmationTest.java
- backend/src/test/java/com/seasonplan/work/domain/WorkCompletionRulesTest.java

## Tests added/updated

- backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java
- backend/src/test/java/com/seasonplan/lifecycle/config/PollenServiceCompositionTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java
- backend/src/test/java/com/seasonplan/work/application/AssignmentParticipationControllerTest.java
- backend/src/test/java/com/seasonplan/work/application/AssignmentParticipationServiceTest.java
- backend/src/test/java/com/seasonplan/work/application/AssignmentReplacementServiceTest.java
- backend/src/test/java/com/seasonplan/work/application/ParticipantQueryValidationTest.java
- backend/src/test/java/com/seasonplan/work/application/WorkHttpSecurityTest.java
- backend/src/test/java/com/seasonplan/work/application/WorkRequestValidationTest.java
- backend/src/test/java/com/seasonplan/work/domain/AssignmentReplacementTest.java
- backend/src/test/java/com/seasonplan/work/domain/FairyAssignmentConfirmationTest.java
- backend/src/test/java/com/seasonplan/work/domain/WorkCompletionRulesTest.java

Checks: git diff --check -- backend ARCH.md = 0; git diff --cached --name-only = ''. No staged files: true. Migration001–018 diff was empty.
