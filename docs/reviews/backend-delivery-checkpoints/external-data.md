# External data and durable owner jobs — delivery

## Result

The retained backend implementation delivers calendar/reference evidence, trusted calendar and metric HTTP clients, durable metric imports and policy-gated task deadline and correction escalation jobs. This fallback completed the missing delivery report and finalized `ARCH.md`. It made no changes to backend source, tests, POM, migrations or frontend, and did not repeat Maven runs. The retained Java 17 `clean verify` therefore still applies to the unchanged code. Independent review is required; this is not acceptance of the full UC-1–UC-5 mission.

**Build proof:** 645 tests, zero failures, errors or skips; 6m42s; finished **2026-11-24T23:42:27Z**. The retained log records `BUILD SUCCESS`, Java 17.0.17, and Spring Boot repackaging of `backend/target/seasonplan-backend-0.1.0-SNAPSHOT.jar`. I independently summed 126 retained Surefire XML suites: 645/0/0/0. The JAR manifest has `Build-Jdk-Spec: 17`, the Boot `JarLauncher` and `Start-Class: com.seasonplan.SeasonPlanApplication`. The latest `backend/src` or POM modification time was 23:34:22Z (`pollen-tree-v1-proposed.json`); the JAR was written at 23:42:27Z, and no `backend/src` or POM file is newer. The original worker's provider failure was after the build, not a build failure. No fresh Maven result is claimed for this documentation handoff.

## Implemented contracts and operation

### Reference and calendar (UC-1 / FR-5)

- Provided `reference.api.ReferenceData`: evaluate the exact `CalendarRequest`, read immutable `Receipt`/`CalendarEvidence`, list metric key/unit identifiers, and page historical territory evidence. `NaturalCalendarValidation` remains the provided compatibility boundary. Historical territory scope is not a territory directory; no names or time zones were inferred.
- Owner `ReferenceDataService` uses private required `CalendarEvidenceClient`, `CalendarEvidenceRepository` and versioned `CalendarEvidencePolicy`. It checks provider version, exact echoed request and validity, then policy acceptance before persisting a receipt. Evidence records the exact evaluated request, contract/rule/snapshot identity, issue and validity times, findings, receipt time and acceptance-policy version. Missing provider or policy cannot create a successful receipt. Calendar policy decides trust/freshness; no default freshness formula was chosen.
- Authenticated, additive HTTP in `ReferenceController`: GET `/reference/metrics`, GET `/reference/territory-evidence` (`limit` 1–100, default 50; `offset` default 0), POST `/reference/calendar-validations` (session CSRF), GET `/reference/calendar-evidence/{id}`. Missing provider/policy yields a sanitized HTTP 503 `REFERENCE_UNAVAILABLE` and capability name. Existing planning REST routes and JSON were not replaced.
- `ExternalDataConfiguration` wires `JdbcCalendarEvidenceRepository` and `RestNaturalCalendarClient`. Set `seasonplan.calendar.base-url`, `api-key` and optionally `timeout-ms` (default 3000) and `max-body-bytes` (default 262144, cap 2000000). Supply an approved `CalendarEvidencePolicy` bean. When an origin is configured, the existing planning adapter delegates to `ReferenceData` even in dev/test; without origin, the legacy permissive fake is available only in explicit dev/test, not prod. The configured-context test checks a single legacy validation bean, the real configured client type, and policy invocation when the provider is unavailable. It does not prove a successful live-provider call.
- **Not delivered here:** linking a receipt ID to an accepted season material revision, typed planning/window changes, save-time conflict rules or the mandatory edit-token change. This implementation's legacy adapter consumes findings, not a receipt link. Those are planning-phase changes.

### Metric source and durable checkpoints (UC-4 / FR-48–53)

- `MetricSourceClient`/`RestMetricSourceClient` maps a bounded page from the proposed sensor REST API. It validates source and plan routing, page bounds, source-version consistency and immutable event IDs in the mapped observations. `MetricIngestion` owns plan/territory and assessment validation, replay identity and the effects of observations. `MetricSourcePolicy` supplies versioned source/plan authority and a constrained system `CurrentActor`, not a role from provider or caller JSON. `MetricAssessmentPolicy` separately supplies approved observation/source/assessment rules. No policy means no authorized import; missing source authority blocks even the remote fetch.
- `JdbcMetricImportJobs` persists job identity, cursor, next run, attempts, lease/token and last policy/error evidence. Claims use `SKIP LOCKED` and a 120-second lease. The read from the provider is outside the season transaction. `MetricImportService` locks the plan, rechecks the current lease, calls `MetricIngestion`, appends `METRIC_SOURCE_IMPORTED` with actual system actor, source version, claim, count and policy, and advances the cursor in one transaction. Empty pages can advance with audit. Failure keeps the cursor; token-scoped retry is capped at 300 seconds and uses the sanitized `SOURCE_IMPORT_UNAVAILABLE` code. Replaying an unchanged source observation reuses its identity; changed payload/provenance is a conflict, not a correction accepted by the scheduler.
- `MetricSourceConfiguration` enables the worker with `seasonplan.metric-source.base-url`, plus `api-key`, `plan-id`, `name`, and optional `timeout-ms`, `max-body-bytes`, `poll-seconds` (60–300, default 60), `batch-limit` (1–500, default 100). Its startup runner provisions one stable configured plan/source pair without resetting the cursor. Scheduler fixed delay is 60 seconds and each pass makes up to ten single-page claims. The stored poll interval sets next eligibility, not an end-to-end delivery-time guarantee. Endpoint changes or source migrations are not a verified provider-cursor portability contract.

### Task deadlines and correction escalation (FR-89 / FR-58)

- Separate work and response owners: `TaskDeadlineService` / `CorrectionEscalationService`, with their own `TaskDeadlineJobs` / `CorrectionEscalationJobs`, concrete JDBC adapters and scheduler entry points. `DeadlineJobsConfiguration` enables schedulers only with `seasonplan.deadline-jobs.enabled=true`. Each scheduler has a 60-second fixed delay, seeds up to 100 eligible missing jobs and makes at most ten claims per pass.
- The worker locks the season and rechecks the lease and current subject/plan state. Pure owner rules (`TaskDeadlineRules`, `CorrectionEscalationRules`) freeze terminal subjects/plans and require a future next run for a repeating decision. Terminal cleanup persists observed facts without policy authority, a fabricated actor, a notice or a mandatory narrative result for an old completed task.
- For live work, approved `TaskDeadlinePolicy` / `CorrectionEscalationPolicy` beans must supply the actor identity, timing, recipients, notice identity and next run/finish decision. Defaults are explicitly unavailable. Missing policy or failed local delivery preparation causes bounded retry and `POLICY_OR_DELIVERY_UNAVAILABLE`, not a success record. Outbox, audit, immutable claim receipt and progress commit together. Receipts preserve observed subject snapshot text and actual policy/actor/notice/scheduling evidence. Stable notice keys deduplicate repeated outbox events; this is not a guarantee of exactly-once external email. Identity-backed role-to-user recipient resolution remains separate work, and escalation does not implement season recovery.

### Proposed provider protocols

Resources under `backend/src/main/resources/openapi/` are OpenAPI 3.0.3, `1-proposed`, explicitly unverified:

| Resource | Mapping and evidence limit |
|---|---|
| `calendar-v1-proposed.json` | `POST /api/v1/calendar/validations`; exact request echo, versions, snapshot and validity/receipt provenance. |
| `metrics-v1-proposed.json` | `GET /api/v1/observations` with plan, source, cursor and limit; bounded pages of stable observations. Retention, cursor replay and end-to-end no-loss behavior at a real provider remain unverified. |
| `pollen-tree-v1-proposed.json` | Documents existing relative Tree routes and reservation statuses. Does not implement or enable new lookup, amendment or release capabilities. |

The two new clients use `shared.http.TrustedJsonClient`: trusted server-configured HTTPS origin, `X-API-Key`, normal certificate/host validation, TLS 1.2+, no redirects, bounded response bytes, response deadline and sanitized errors. Explicit loopback HTTP construction is test-only. Local HTTP stub tests prove request/response mapping and error behavior, not live provider support or TLS rollout. No pollen runtime route, JSON shape, provider call or durable execution path was changed. Generic 404/unknown still cannot prove absence or permit redispatch. Existing uncertainty barriers, receipt/local-application phases, current-material funding and outbox-before-spend remain in force.

## Forward migrations and privileges

- **033 — `033-calendar-evidence.sql`:** `calendar_validation_evidence`; JSON identity/evidence/validity checks, append-only protections, runtime SELECT/INSERT only.
- **034 — `034-metric-import-jobs.sql`:** `metric_import_jobs`; plan/source identity, bounds and lease constraints, due index, immutable identity, runtime SELECT/INSERT and column-limited progress UPDATE; new metric import audit action.
- **035 — `035-deadline-escalation-jobs.sql`:** distinct task and correction job/receipt tables, due indexes, subject/plan/claim checks, immutable receipts and job identities, two new audit actions. Runtime SELECT/INSERT and column-limited job UPDATE; no receipt UPDATE/DELETE/TRUNCATE grants.

All three are included after 032 in the master changelog. No new sequences and no historic business evidence was backfilled. Migrations 001–018 have no tracked diff; this fallback did not edit 019–032 or 033–035. PostgreSQL protections do not constrain a privileged administrator.

## Actual RED/GREEN command evidence

These are retained executions, not commands rerun during this fallback. Each selected test command used the following PowerShell wrapper (the original log varies `Select-Object -Last` only):

```powershell
powershell.exe -NoProfile -Command 'docker run --rm -v X:\projects\seasonPlan:/workspace -v C:\Users\pochk\.m2:/root/.m2 -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" "-Dtest=SELECTION" test 2>&1 | Select-Object -Last 22; exit $LASTEXITCODE'
```

Final command used `mvn -B "-Dapi.version=1.44" clean verify` in that wrapper with `Select-Object -Last 42`. Source for specific test invocations, RED causes and GREEN totals: retained original `9cb30fad-0ac3-430b-92c1-482fcc092e67/run-0/session.jsonl`. Line references below address the retained log; focused counts are not added to the final count.

| Retained `-Dtest` selections | Actual result |
|---|---|
| `CalendarHttpClientTest`; `ReferenceDataTest` | Compile RED for missing transport/client and missing owner service/ports (lines 29, 43). GREEN for the first selection: 1; combined `ReferenceDataTest,CalendarHttpClientTest`: 3 (37, 45). |
| `MetricSourceClientTest,PostgresExecutionRepositoriesTest#calendarEvidenceSurvivesRestartAndRejectsMutationAndMissingIdentity`; `ReferenceControllerTest` | Compile RED for missing sensor client; integration then RED for missing calendar evidence table; controller compile RED before implementation (49, 51, 59). Combined `ReferenceControllerTest,CalendarHttpClientTest,ReferenceDataTest,MetricSourceClientTest,NaturalCalendarConfigurationTest,PostgresExecutionRepositoriesTest#calendarEvidenceSurvivesRestartAndRejectsMutationAndMissingIdentity` first exposed timestamp JSON/SQL mismatch; after ISO timestamp serialization GREEN: 9 (67, 69). |
| `PostgresExecutionRepositoriesTest#metricCursorLeaseRetriesAndRestartNeverAdvanceBeforeImportCommits` | Compile RED for missing metric job contracts/service (also an initial test role typo), then PostgreSQL RED for missing table; corrected test failure-code fixture after 034 (73, 77, 79). GREEN with `CapabilityDependencyTest,OwnerQueryBoundaryTest`: 6 (81). |
| `MetricImportSchedulerTest`; `CorrectionEscalationJobTest,TaskDeadlineJobTest` | Missing schedulers and policy adapters RED (85, 95). `MetricImportSchedulerTest,MetricSourceClientTest,CalendarHttpClientTest,ReferenceDataTest,ReferenceControllerTest,CapabilityDependencyTest,OwnerQueryBoundaryTest` GREEN 11 (87); deadline/escalation focused GREEN 2 at this checkpoint (103). |
| `ExternalDataJobsPostgresTest` | Missing repositories RED (109); corrected test fixtures to use required persisted plan values and legal correction transitions rather than loosen database guards (111, 113). Combined `ExternalDataJobsPostgresTest,CorrectionEscalationJobTest,TaskDeadlineJobTest,MetricImportSchedulerTest,CapabilityDependencyTest,OwnerQueryBoundaryTest` GREEN 10 (117). |
| `ReferenceControllerTest,CalendarHttpClientTest`; `ReferenceControllerTest` | Behavioral RED for catalog JSON key/unit mapping; compile RED for missing stable unavailable error (123, 127). `ReferenceControllerTest,ReferenceDataTest,CalendarHttpClientTest,MetricSourceClientTest` GREEN 7 (129), including local stub denial, bad evidence/scope, body limit, slow body and no redirect forwarding. |
| `PostgresExecutionRepositoriesTest#calendarEvidenceSurvivesRestartAndRejectsMutationAndMissingIdentity` | Added historical territory evidence assertion; missing query RED (135), GREEN with `ReferenceDataTest,ReferenceControllerTest`: 5 (137). `RuntimeDatabasePrivilegesTest,ImmutableCommandContractTest,OperationalHttpSecurityTest` GREEN 29 (139). |
| `ExternalDataJobsPostgresTest#correctionEscalationRetriesAtomicallyAndRestartDoesNotRepeatNotice`; `PostgresExecutionRepositoriesTest#metricCursorLeaseRetriesAndRestartNeverAdvanceBeforeImportCommits` | Behavioral RED for incomplete subject snapshot and for allowing direct checkpoint completion outside the command transaction (141, 147). `ExternalDataJobsPostgresTest` GREEN 2 after snapshot evidence; cursor method GREEN 1 after transaction guard (143, 149). |
| `ProposedContractDocumentTest` | RED before proposed resources were published (155); first follow-up command aborted (159), not GREEN evidence. The final Surefire report confirms the proposal/version/link test passed in the full run. |
| `PollenServiceCompositionTest#configuredCalendarHasOneLegacyBoundaryAndUsesApprovedPolicyAndRealClient,ExternalDataJobsPostgresTest`; `TaskDeadlineRulesTest,CorrectionEscalationRulesTest` | Behavioral RED: duplicate legacy calendar boundary and terminal subjects still claimable when policies are unavailable (168); pure rule classes missing at compile RED (174). Removed duplicate legacy interfaces, extracted pure owner rules and ran terminal cleanup before policy. A follow-up had two scheduler unit failures from a transaction mock that did not execute the callback; fixed fixtures and `TaskDeadlineJobTest,CorrectionEscalationJobTest` GREEN 2 (176, 178). Final full run verifies configured composition, pure rules and real PostgreSQL terminal cleanup together. |
| **`clean verify`** | **GREEN 645/0/0/0, executable JAR, 6m42s (191–192).** Includes configured metric wiring and all prior work, operational, reporting, pollen, architecture, privileges and compatibility tests. No test excluded or disabled. |

Boundary notes: `PostgresExecutionRepositoriesTest#metricCursorLeaseRetriesAndRestartNeverAdvanceBeforeImportCommits` uses real PostgreSQL, real transaction/audit and a test ingestion collaborator to inject failure. Actual observation dedup and rollback are also exercised by the retained owner ingestion tests; this is not a single live-provider-to-database end-to-end test. `ExternalDataJobsPostgresTest` uses PostgreSQL 14, persisted claims, real subject repositories, transaction and outbox; it proves rollback, restart, stable notice dedup and terminal cleanup with approved test policies or explicit unavailable policy. The context tests prove selected beans and connections to the policy boundary; stub and context results do not imply successful deployment.

## Changed paths

**This fallback only:** `ARCH.md` and this managed delivery report. The architecture catalog names the actual `ReferenceData` and required ports, documents the new schedules and reconciles earlier pending statements. It has one §14.8 and one §14.7 (a redundant reporting copy was also removed without removing the reporting inventory). It includes diagrams for provided/required interfaces and calendar evaluation, metric lease/import and deadline/escalation interactions. No source, migration or test changes were needed.

**Retained external-phase implementation** (paths below relative to `backend/src/main/java/com/seasonplan/`):

- `audit/api/AuditAction.java`
- `bootstrap/DeadlineJobsConfiguration.java`, `bootstrap/ExternalDataConfiguration.java`, `bootstrap/LifecycleConfiguration.java`, `bootstrap/MetricSourceConfiguration.java`
- `shared/http/TrustedJsonClient.java`
- `reference/api/CalendarEvidence.java`, `reference/api/ReferenceData.java`, `reference/api/ReferenceUnavailableException.java`
- `reference/application/ReferenceDataService.java`, `reference/application/UnavailableCalendarEvidencePolicy.java`
- `reference/application/port/CalendarEvidenceClient.java`, `reference/application/port/CalendarEvidencePolicy.java`, `reference/application/port/CalendarEvidenceRepository.java`
- `reference/adapter/out/http/RestNaturalCalendarClient.java`, `reference/adapter/out/persistence/JdbcCalendarEvidenceRepository.java`
- `monitoring/application/MetricImportService.java`, `monitoring/application/UnavailableMetricSourcePolicy.java`
- `monitoring/application/port/MetricImportJobs.java`, `monitoring/application/port/MetricSourceClient.java`, `monitoring/application/port/MetricSourcePolicy.java`
- `monitoring/adapter/in/scheduling/MetricImportScheduler.java`, `monitoring/adapter/out/http/RestMetricSourceClient.java`, `monitoring/adapter/out/persistence/JdbcMetricImportJobs.java`
- `response/application/CorrectionEscalationService.java`, `response/application/UnavailableCorrectionEscalationPolicy.java`, `response/application/port/CorrectionEscalationJobs.java`, `response/application/port/CorrectionEscalationPolicy.java`, `response/domain/CorrectionEscalationRules.java`, `response/adapter/in/scheduling/CorrectionEscalationScheduler.java`, `response/adapter/out/persistence/JdbcCorrectionEscalationJobs.java`
- `work/application/TaskDeadlineService.java`, `work/application/UnavailableTaskDeadlinePolicy.java`, `work/application/port/TaskDeadlineJobs.java`, `work/application/port/TaskDeadlinePolicy.java`, `work/domain/TaskDeadlineRules.java`, `work/adapter/in/scheduling/TaskDeadlineScheduler.java`, `work/adapter/out/persistence/JdbcTaskDeadlineJobs.java`
- `workflows/adapter/in/web/ReferenceController.java`, `workflows/adapter/in/web/LifecycleExceptionHandler.java`, `workflows/adapter/in/web/OperationalRequestExceptionHandler.java`

**Retained resources** (relative to `backend/src/main/resources/`): `db/changelog/db.changelog-master.yaml`, `db/changelog/changes/033-calendar-evidence.sql`, `db/changelog/changes/034-metric-import-jobs.sql`, `db/changelog/changes/035-deadline-escalation-jobs.sql`, `openapi/calendar-v1-proposed.json`, `openapi/metrics-v1-proposed.json`, `openapi/pollen-tree-v1-proposed.json`.

**External-phase tests added or updated** (relative to `backend/src/test/java/com/seasonplan/`):

- `reference/CalendarHttpClientTest.java`, `reference/ReferenceControllerTest.java`, `reference/ReferenceDataTest.java`, `reference/ProposedContractDocumentTest.java`
- `monitoring/application/MetricImportSchedulerTest.java`, `monitoring/application/MetricSourceClientTest.java`, `monitoring/application/MetricSourceConfigurationTest.java`
- `work/application/TaskDeadlineJobTest.java`, `work/domain/TaskDeadlineRulesTest.java`, `response/application/CorrectionEscalationJobTest.java`, `response/application/CorrectionEscalationRulesTest.java`
- `lifecycle/infrastructure/jdbc/ExternalDataJobsPostgresTest.java`, `lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java`, `lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java`
- `lifecycle/config/PollenServiceCompositionTest.java`, `ritual/application/OperationalHttpSecurityTest.java`, `architecture/ImmutableCommandContractTest.java`

## Review limits and next step

- Live calendar/sensor/provider agreement, credentials, approved policy beans and identities have not been configured or verified. Missing rules fail closed. Pollen safe optional capabilities remain off. No real external success, indefinite replay, remote inventory or exactly-once guarantee is claimed.
- Accepted-plan evidence linkage and required edit tokens are next planning-phase work. Identity/notification resolution is next identity-phase work. These jobs do not supply missing season recovery/cancellation/authorization rules or formal load, backup, privileged-admin immutability, FreeBSD or deployment proof.
- Documentation checks: `git diff --check -- ARCH.md backend` passed (Windows line-ending warning only); tested for unique numbered §14 headings and paired fences; parsed three proposed JSON resources and inspected paths. `git diff --exit-code` over tracked migrations 001–018 passed. `git diff --cached --name-only` was empty. **No staged files.** No `.env` read, staging, commit, push, data destruction, or edits to protected user files, scripts, diagrams or previews by this fallback.

Recommended next step: independent acceptance review of the retained source/test diff and this evidence, then continue accepted-plan linkage and concurrency in the planning phase. No reviewer sign-off is asserted here.
