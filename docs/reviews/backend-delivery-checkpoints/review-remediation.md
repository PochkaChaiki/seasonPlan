# Backend review remediation — native continuation

**Complete for the authorized remediation; independent rereview is pending.**

Scope: the single remediation resumed at HEAD `ad031b87451d281d97eddd976b6cfc931680086b`. This report is implementation evidence, not independent review acceptance or release approval. No earlier delivery slice was replayed. All backend commands used named, sequential `seasonplan-backend:latest` containers (Temurin 17.0.17) with the prescribed Windows repository, Maven-cache and Docker-socket binds, `TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal` and Docker API 1.44. PostgreSQL tests used real `postgres:14` Testcontainers. Maven ran with `-B -Dapi.version=1.44`.

## Review traceability

| Finding | Change and evidence |
|---|---|
| Tree mutation 404 | Generic mutation 404 now leaves an uncertain operation, not a definitive denial. A provider not-found during a dispatched intent cannot clear the cross-kind barrier. Initially missing unbound resources keep normal lookup semantics; lookup absence never proves funding/retry authority. `RestPollenTreeClientTest` exercises actual HTTP stubs, and journal tests protect no redispatch and cross-kind blocking. |
| Conditional approval | `SeasonApprovalEvidence` records an exact validated reference, current approval, actor, time and policy version under the season lock. Active owner role and approved validation policy are required. Checklist toggling cannot supply condition evidence. PostgreSQL HTTP tests exercise role, stale revision, invalid reference, replay and actual `RITUAL_READY` with stored evidence. |
| Chief launch sanction | A Chief-only command appends the current approval’s immutable sanction. Launch keeps current readiness and separate launch policy, atomically consumes the latest sanction once and retains approved completion policy. Diagnosis/failure is still possible; historical start rows get no invented sanction. PostgreSQL tests cover original receipts, actor, denied unapproved start, non-reuse, and replay after failure. |
| Provisioned eligibility | Work checks actual provisioned talent and coverage in creation, self-confirmation and task rescheduling under participant locks; provisioning uses the same lock. Role and talent are separate. Older assignments without provisioned evidence retain the existing compatibility guards. PostgreSQL tests cover incompatible proposal, ineligible self-confirmation and denied reschedule. |
| Deviation response | Versioned assessment cannot record a deviation without correction and an automatic alert with recipients. Existing correction key reuse must match season and incident scope. Unit and PostgreSQL tests cover invalid specification, rollback, replay, correction and mandatory critical emergency. No default score, threshold, recipient, or classification policy was introduced. |
| Calendar renewal | Chief-scoped explicit renewal needs an approved authorization and renewal policy. Reference fetches fresh evidence for the exact current approved scope outside the write lock. Season rechecks state, revision, approval and previous link under lock; append and audit are atomic. PostgreSQL tests cover expired current evidence, unconfigured failure, audit rollback, exactly one successful concurrent link, restart and readiness writing the renewed receipt. |
| Role KPI | The reporting owner captures approved policy version and role values with immutable source draft facts. Presentation and approval preserve them. Stored version reads and approved exports do not recalculate; older or factual-only reports get no fabricated results. PostgreSQL test changes the policy to unavailable after approval, reloads the version and verifies role KPI in HTML and parsed PDF. |
| Active account | The common Spring security chain checks that the retained session UUID is still active before route authorization. It does not replace role and ownership checks. PostgreSQL HTTP proves disabled sessions cannot access legacy data or submit; security slices retain role, scope and CSRF cases. |
| UC-2 automatic return | Only a definitive locally applied latest bound rejection for the current revision and review cycle can return `SUBMITTED`/`VERIFIED`. Return, reason, original actor, provider linkage, audit, receipt application and planner notice are atomic. A different potentially authoritative confirmed receipt vetoes auto-return but is not a source of funding. A live rejected lookup cannot return the plan during approval. PostgreSQL tests cover applicable auto-return, the veto, late receipt across unchanged-material resubmission, publication failure rollback and replay with no redispatch. The Chief's explicit reasoned return remains. |

`ARCH.md` §§14.5–14.14 and `backend/README.md` describe the effective contracts, local transaction boundaries and limits. No native diagram, frontend source, protected path, earlier migration (001–044), archive report or unrelated note was changed. No `.env`, production provider, staging, commit, push, reset or clean operation was used; Maven clean only removes generated build output.

## Residual limits for independent rereview

- Approved condition validation, calendar renewal/freshness, launch/completion authority, metric/response policy, KPI formula/attribution and other already documented policy inputs must be supplied for affected production operations. No permissive defaults were added. Approved historical reports and ritual starts are not backfilled.
- The confirmed review's MEDIUM limitations remain by supervisor direction: a finished task reminder does not rearm after deadline changes; unsupported pre-dispatch consumption lookup can leave a pending operation; incident amendment ordering may disagree with commit ordering; group task operations are not implemented. The UC-2 automatic-return branch is now shown. No full SRS delivery or acceptance is inferred from test results.
- Provider proposals and local fixtures do not verify real calendar, Tree, metric-source or mail services. No deployment, NFR, FreeBSD, or restore evidence is claimed.

## Validation — completed 2026-11-27

- `seasonplan-remediation-behavior-red`: 100 tests, 11 failures, 1 error, 0 skipped (2026-11-26 20:41:04Z), before production changes. The KPI error was the missing durable evidence unavailable exception.
- The first resumed focused command exposed an ambiguous JDBC row mapping; the first resumed RED attempt then exposed two unupdated test fixture constructors/imports. Both stopped at compile and are not behavioral results.
- `seasonplan-remediation-resumed-behavior-red`: 31 tests, 5 failures, 0 errors/skips at 2026-11-27 05:39:43Z. Three expected behavioral failures: rejected GET returned a resubmitted plan; a rejected replacement demoted a possibly funded season; assessment permitted a deviation without an automatic alert. Other failures were an absent test-only condition policy and omitted sanction operation ID in the HTTP fixture. These fixtures were corrected without weakening guard assertions.
- `seasonplan-remediation-resumed-green`: 283 tests, 1 failure, 3 errors, 0 skipped. The unaccepted 045 constraint omitted the existing `POLLEN_CAPACITY_DEFICIT` action; a linked-participant fixture lacked valid talent/availability, and the shared educational fake capacity was too small for the expanded tests. The audit action was restored in 045 (001–044 unchanged); positive fixtures now supply authoritative facts and adequate test-only capacity. The capacity-denial case still forces real denial with an oversized request.
- `seasonplan-remediation-resumed-regressions`: all 7 selected PostgreSQL lifecycle tests passed. The new calendar concurrency assertion stopped before exercising the race: Mockito invoked its old fixture while replacing the stub. The fixture was corrected to `doAnswer`, without relaxing any assertion.
- `seasonplan-remediation-resumed-calendar-green`: exit 0 at 2026-11-27 05:53:12Z; 1 test, zero failures, errors, or skips. It verified expired approval evidence, out-of-transaction provider scope, audit rollback, the concurrent winner/loser, immutable approval, readiness linkage and append-only guards in real PostgreSQL.
- First full `clean verify` in `seasonplan-remediation-resumed-final`: exit 1, 2026-11-27 05:53:19–06:01:14Z, 702 tests, 3 failures, 0 errors/skips. Two unchanged architectural rules rejected Jackson annotations on the report domain. The notification fixture hit the shared delivery queue batch limit. JSON omission is now implemented by a reporting adapter module shared by Spring HTTP and JDBC; the fixture polls bounded real batches without changing production scheduling or weakening its exactly-one assertion.
- **Current-source full GREEN**: `seasonplan-remediation-resumed-verify` (`ac2c205941ec3f1644ad513074cd816fb79da1564de3e9c86d82165671bd3565`), `mvn -B -Dapi.version=1.44 clean verify`, exit 0, 2026-11-27 **06:02:09–06:10:33Z**. Maven time 8m21s. **702 tests, 0 failures, 0 errors, 0 skips**; independent sum across 128 Surefire XML suites agrees. No exclusions. Logs show Java 17.0.17, real `postgres:14`, all four changesets in migration 045 and 83 total changesets on a fresh DB. The lifecycle PostgreSQL class passed all 56 tests. No Maven runner remained active.
- Repackaged `backend/target/seasonplan-backend-0.1.0-SNAPSHOT.jar`: **67,691,494 bytes**; SHA-256 `0565d29ae923918eb560f9a7ec53eb0dd4eb6bde5d9e97cfe76dde594b7c4650`. Manifest: `Build-Jdk-Spec: 17`, Spring Boot 3.2.12, `Start-Class: com.seasonplan.SeasonPlanApplication`. The archive contains migration 045 and `ActiveSessionFilter`, `SeasonApprovalEvidenceService` and `SeasonReportJson`.
- `git diff --check -- ARCH.md backend frontend`: exit 0 (line-ending warnings only). Independent whitespace scan of all 273 untracked backend/frontend files: no findings. Protected path status unchanged from entry; tracked earlier migrations have no diff and all 26 untracked earlier migration files match the saved snapshot. No staged files (`git diff --cached --quiet`: exit 0).
- Frontend checks, 2026-11-27 05:40:29–05:40:49Z: `npm.cmd test -- --run`: 55 passed, five files; lint 0 errors, existing Fast Refresh warning at `AuthContext.jsx:63`; build passed. No frontend source changes.

## Exact remediation file paths (77)

- `ARCH.md`
- `backend/README.md`
- `backend/src/main/java/com/seasonplan/audit/api/AuditAction.java`
- `backend/src/main/java/com/seasonplan/bootstrap/ApprovalEvidenceConfiguration.java`
- `backend/src/main/java/com/seasonplan/bootstrap/LifecycleConfiguration.java`
- `backend/src/main/java/com/seasonplan/bootstrap/ReportingConfiguration.java`
- `backend/src/main/java/com/seasonplan/bootstrap/SecurityConfiguration.java`
- `backend/src/main/java/com/seasonplan/identity/adapter/out/spring/ActiveSessionFilter.java`
- `backend/src/main/java/com/seasonplan/monitoring/application/port/MetricAssessmentPolicy.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/fake/InMemoryPollenIntentRepository.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/http/RestPollenTreeClient.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/persistence/JdbcPollenIntentRepository.java`
- `backend/src/main/java/com/seasonplan/pollen/application/PollenService.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenIntentRepository.java`
- `backend/src/main/java/com/seasonplan/pollen/domain/PollenIntent.java`
- `backend/src/main/java/com/seasonplan/reporting/adapter/out/export/SnapshotReportExporter.java`
- `backend/src/main/java/com/seasonplan/reporting/adapter/out/persistence/JdbcSeasonReportRepository.java`
- `backend/src/main/java/com/seasonplan/reporting/adapter/out/serialization/SeasonReportJson.java`
- `backend/src/main/java/com/seasonplan/reporting/application/SeasonReportService.java`
- `backend/src/main/java/com/seasonplan/reporting/application/SeasonReportingService.java`
- `backend/src/main/java/com/seasonplan/reporting/domain/SeasonReport.java`
- `backend/src/main/java/com/seasonplan/response/application/MetricReactionService.java`
- `backend/src/main/java/com/seasonplan/response/domain/IncidentResponsePolicy.java`
- `backend/src/main/java/com/seasonplan/ritual/adapter/out/persistence/JdbcRitualStartRepository.java`
- `backend/src/main/java/com/seasonplan/ritual/api/ReadinessEvaluation.java`
- `backend/src/main/java/com/seasonplan/ritual/application/RitualCommandService.java`
- `backend/src/main/java/com/seasonplan/ritual/application/port/RitualStartRepository.java`
- `backend/src/main/java/com/seasonplan/ritual/domain/RitualLaunchRules.java`
- `backend/src/main/java/com/seasonplan/ritual/domain/RitualReadinessPolicy.java`
- `backend/src/main/java/com/seasonplan/season/adapter/out/persistence/JdbcApprovalEvidenceStore.java`
- `backend/src/main/java/com/seasonplan/season/api/ReservationRejection.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonApprovalEvidence.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonReadiness.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonApprovalEvidenceService.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonCalendarEvidence.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonPlanService.java`
- `backend/src/main/java/com/seasonplan/season/application/port/ApprovalConditionPolicy.java`
- `backend/src/main/java/com/seasonplan/season/application/port/ApprovalEvidenceStore.java`
- `backend/src/main/java/com/seasonplan/season/application/port/CalendarRenewalPolicy.java`
- `backend/src/main/java/com/seasonplan/season/domain/ApprovalEvidenceRules.java`
- `backend/src/main/java/com/seasonplan/season/domain/SeasonPlanPolicy.java`
- `backend/src/main/java/com/seasonplan/work/application/AssignmentParticipationService.java`
- `backend/src/main/java/com/seasonplan/work/application/MagicTaskService.java`
- `backend/src/main/java/com/seasonplan/work/application/ParticipantProvisionService.java`
- `backend/src/main/java/com/seasonplan/work/application/ProvisionedParticipantEligibility.java`
- `backend/src/main/java/com/seasonplan/work/domain/TaskPreparationPolicy.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/SeasonApprovalEvidenceController.java`
- `backend/src/main/java/com/seasonplan/workflows/application/ComputedRitualReadinessChecker.java`
- `backend/src/main/java/com/seasonplan/workflows/application/ReportSourceAdapters.java`
- `backend/src/main/resources/db/changelog/changes/045-current-approval-evidence.sql`
- `backend/src/main/resources/db/changelog/db.changelog-master.yaml`
- `backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java`
- `backend/src/test/java/com/seasonplan/domain/ResourceEvidencePolicyTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/api/LifecycleAuthorizationSecurityTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/api/NotificationControllerSecurityTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/config/PollenServiceCompositionTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/http/RestPollenTreeClientTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/MaterialRevisionPersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PollenConsumptionPersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PollenJournalPersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresLifecyclePersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/MagicTaskServiceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/MetricReactionServiceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenConsumptionSafetyTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenDurableCommandTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenReservationBoundaryTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenTestServices.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonPlanServiceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonPlanTestFixture.java`
- `backend/src/test/java/com/seasonplan/ritual/application/OperationalHttpSecurityTest.java`
- `backend/src/test/java/com/seasonplan/ritual/application/RitualCommandServiceTest.java`
- `backend/src/test/java/com/seasonplan/security/api/AdministrationSecurityContractTest.java`
- `backend/src/test/java/com/seasonplan/security/api/AuthenticationSecurityContractTest.java`
- `backend/src/test/java/com/seasonplan/work/application/AssignmentParticipationServiceTest.java`
- `backend/src/test/java/com/seasonplan/work/application/WorkHttpSecurityTest.java`
