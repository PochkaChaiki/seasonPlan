# Backend delivery — restart checkpoint

**Paused at the user's request on 2026-11-25. No further implementation is authorized by this note.**

## 1. Current state

- Refactoring and implementation have stopped. The last bounded test command finished before the worker returned its checkpoint.
- Workflow `9552a378-2432-44c2-8f76-ca2148c82604` ended with `blocked` / `bounded-query-dashboard-delivery`, intentionally. Integration, independent review and remediation did **not** start.
- No Maven container was running at the final check. Exited named containers retain build logs. Check again before any later build.
- No files were staged, committed, pushed or reverted by this delivery. The working tree contains both retained agent work and unrelated user changes. Do not reset, clean or discard it.
- Git HEAD at pause: `ad031b87451d281d97eddd976b6cfc931680086b`. This is a reference point, not a commit of the current work.
- **The current checkout is not green. Two report-ownership regression tests remain RED. Do not deploy or describe the current source as accepted.**

Start with this note and [the detailed query pause report](backend-delivery-checkpoints/bounded-query-paused.md). That report lists the exact files changed in the unfinished slice.

## 2. Verification: distinguish the checkpoints

| Checkpoint | Actual evidence | What it does not prove |
| --- | --- | --- |
| Latest full backend GREEN | Java 17 `clean verify`, **676 tests, 0 failures/errors/skips**, packaged JAR; 2026-11-25 10:08:38 UTC. Container `seasonplan-identity-final`. | Predates bounded-query changes and migration 043. Not a pass for current source. |
| Bounded-query focused GREEN | **18 tests, 0 failures/errors/skips**, including real PostgreSQL and architecture checks; 10:31:26 UTC. Container `seasonplan-query-green`. | Not a full suite; predates the two new report-read regression tests. |
| Invalid intermediate selection | `seasonplan-query-auth-red` executed **0 tests**. | Neither RED nor GREEN evidence. Do not count it as a pass. |
| Current report-read RED | **2 tests, 1 failure, 1 error, 0 skips**; 10:36:34 UTC. Container `seasonplan-query-auth-red2`. | No production fix has been implemented. One fixture also needs its history method stubbed. |
| Latest frontend evidence | **55 tests passed** and Vite build passed in the planning phase. | No fresh frontend lint/full check at this pause. Later slices did not change frontend code. |

All times above are UTC on 2026-11-25. Current `backend/target` reports may contain mixed focused-run output. Do not sum those files and call the result a new full pass. The packaged JAR is from an earlier full build, not proof of current source.

## 3. Exact next development step — only after permission to continue

File: `backend/src/test/java/com/seasonplan/lifecycle/service/ReportingDeliveryTest.java`.

Retained tests:

- `reportReadUsesAccountUuidWhenCreatorIsAnAccount`
- `reportReadDoesNotTreatAnAccountUuidAsAnotherUsersUsername`

They expose a report-read ownership defect in the retained `SeasonReportingService`:

1. A planner whose account UUID is the recorded creator is denied when the username differs.
2. A different account whose username equals that creator UUID passes the owner gate. In the current test it then reaches an unimplemented in-memory `history` method, rather than the expected access denial.

Resume with small RED-GREEN steps:

1. Correct the `reportReads` test fixture to provide a `SeasonReportRepository.history` result, for example an empty list. Keep both ownership assertions. Run them again and verify failure for the ownership reason before changing production code.
2. Inspect `ReportHistoryService` and `SeasonReportingService`. Apply one consistent read-ownership rule: canonical UUID creators compare to `CurrentActor.userId()` only; non-UUID legacy creators retain the established username rule. Retain the established role checks. A username must not impersonate another account UUID.
3. Keep command authorization separate: presentation updates currently call the private `read` helper, so a read-helper change must not relax their existing command permission. Preserve routes, response shapes and actual actor evidence.
4. Run the authorization tests, relevant report/HTTP/PostgreSQL and architecture regressions to GREEN.
5. Run one complete Java 17 `clean verify` for current source, all tests enabled. Do not edit source while it is running.

Do not remove the RED tests, weaken their assertions, repeat the already implemented query slice, or infer acceptance from the older 676-test result.

## 4. Retained implementation

One Spring Boot/Maven modular monolith and one PostgreSQL database remain the target. Owner modules use immutable public contracts; workflow adapters gather facts; domain policies decide; bootstrap wires implementations. No internal HTTP or microservices.

The following implementation phases are retained, not independently accepted as a complete release:

| Area | Retained work | Detailed checkpoint |
| --- | --- | --- |
| Work | Participation/account linkage, confirmation, immutable replacement history, execution facts, queries and HTTP | [Work](backend-delivery-checkpoints/work-participation.md) |
| Operational APIs | Ritual start/protocol/finish replay, measurement ingestion, response history, safe pollen transport | [Operational APIs](backend-delivery-checkpoints/operational-apis.md) |
| UC-5 | Persistent versioned reports, policy gates, completion/archive, real Unicode HTML/PDF export | [Reporting](backend-delivery-checkpoints/reporting.md) |
| External data/jobs | Proposed trusted HTTPS calendar and metric clients, calendar evidence, durable imports/deadline jobs | [External data](backend-delivery-checkpoints/external-data.md) |
| Planning/readiness | Snapshot edit tokens, typed schedule, conflict policy, material history, copy policy, calendar linkage and readiness evidence | [Planning](backend-delivery-checkpoints/planning.md) |
| Resource/season control | Demand evidence, capability-gated pending amendments, warning policy, explicit operational decisions and emergency restrictions | [Resource/control](backend-delivery-checkpoints/resource-and-season-control.md) |
| Identity/notification/audit | Active-user recipient directory, real UUID inbox delivery, independent channels, producers/retry, audit queries and seals | [Identity/delivery/audit](backend-delivery-checkpoints/identity-notification-audit.md) |
| Bounded reads — unfinished | Owner SQL paging/filtering/history and local-evidence dashboard; focused GREEN, then report ownership RED | [Paused query slice](backend-delivery-checkpoints/bounded-query-paused.md) |

The full [requirements/contract matrix](backend-delivery-checkpoints/requirements-and-contract-plan.md) is retained too. Some original checkpoint artifacts use structured JSON; read the complete `summary`, not only the status. These are historical implementation reports, not fresh independent reviews.

Important current files:

- `ARCH.md`, especially §§14.9–14.12. Final integration/document consistency is still pending.
- `backend/src/main/java/com/seasonplan/bootstrap/BoundedReadConfiguration.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/BoundedReadController.java`
- `backend/src/main/java/com/seasonplan/workflows/application/SeasonDashboard.java`
- Owner browse/history APIs and JDBC adapters listed in the detailed pause report.
- `backend/src/main/java/com/seasonplan/reporting/application/ReportHistoryService.java`
- `backend/src/main/java/com/seasonplan/reporting/application/SeasonReportingService.java`
- `frontend/src/api/lifecycleApi.js` and `frontend/src/features/seasonPlanning/SeasonPlanningPage.jsx`: approved edit-token compatibility changes; no new screens.

## 5. Database and safety rules to preserve

- Preserve migrations **001–043**. The query slice adds index-only `043-bounded-read-indexes.sql`, included in the master changelog and applied successfully in its PostgreSQL tests. This is not production rollout evidence. Allocate later migrations forward; do not rewrite historical evidence.
- Separate plan edit tokens from material revisions. Existing PATCH needs the strong quoted `If-Match` from the original loaded form snapshot. Missing/malformed/stale responses are 428/400/412. An unrelated GET must not upgrade a stale form's token. Keep legacy success JSON intact.
- Preserve durable pollen intent, outside-transaction dispatch, independent receipt and atomic local binding/audit/outbox. Preserve cross-kind uncertainty barriers, original actor/key/replay and current-material funding. GETs do not retrofit funding. Tree remains stock authority; generic 404 is not proof of safe absence.
- Preserve explicit emergency recovery, terminal freeze, legacy task completion compatibility and mandatory critical emergency transitions. No arbitrary status setter or caller-asserted successful stabilization.
- Undefined formulas, permissions, conflict/template/catalog rules, recovery and cancellation authority remain explicit versioned policy ports with unavailable/denied production defaults. Do not replace these with invented permissive rules.
- Proposed provider clients/contracts and stub tests are not live capability verification. Missing provider amendment/replacement/release/lookup clearance stays unavailable where required.
- Keep module DAG, owner-private repositories, immutable API and runtime audit protections. Do not weaken architecture tests.

Protected user paths remain unrelated user work: `.gitignore`, `arch_docs/.obsidian/workspace.json`, `arch_docs/TestPlan.md`, `arch_docs/RiskList.md`, `scripts/`, and **all** `arch_docs/diagrams/` (VPP, previews, XML, tooling, locks). Their dirty status is not permission to overwrite or revert them. Do not read `.env`, stage, commit, push or delete data.

## 6. Remaining delivery sequence

After renewed user authorization:

1. Finish the report-read RED/GREEN step and the bounded-query slice; verify all current source.
2. Perform the pending integrated FR/UC matrix check. Verify actual APIs, domain behavior, owner storage, adapters, HTTP and bootstrap for every defined backend requirement; implement genuine omissions with TDD rather than hiding them behind a policy label.
3. Finalize coherent `ARCH.md` and minimal backend/contract documentation. Preserve native Visual Paradigm files.
4. Run full Java 17 backend verification and frontend tests/lint/build. Check whitespace, protected paths and no staged files.
5. Obtain fresh independent read-only expanded-scope review. Acceptance requires zero HIGH/CRITICAL and truthful defined-backend coverage. The former workflow allowed one bounded remediation and final rereview, not an unlimited loop.

The older architecture review 9 accepted an earlier resource-safety scope only. It is not acceptance of these expanded changes. New UI screens, live provider verification, FreeBSD/deployment, restore, performance/load and availability proof are excluded or still unproved.

## 7. Commands and recovery data

Use Windows PowerShell 5.1 and `npm.cmd`. Host PATH Java 24 cannot run the pinned Mockito/Byte Buddy reliably; compiler `release=17` alone does not select a Java 17 test JVM. Use the actual Java 17 image and Docker API 1.44.

Check the state before any later run:

```powershell
git status --short
git diff --cached --name-only
docker ps --filter "ancestor=seasonplan-backend:latest"
docker logs --tail 80 seasonplan-query-auth-red2
```

Full verification, from `X:\projects\seasonPlan` in PowerShell, **only when continuation is authorized**:

```powershell
docker run --rm --mount "type=bind,source=X:\projects\seasonPlan,target=/workspace" --mount "type=bind,source=C:\Users\pochk\.m2,target=/root/.m2" --mount "type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock" -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" clean verify
```

For the immediate regression, replace `clean verify` with:

```text
"-Dtest=ReportingDeliveryTest#reportReadUsesAccountUuidWhenCreatorIsAnAccount+reportReadDoesNotTreatAnAccountUuidAsAnotherUsersUsername" test
```

Run only one Maven process. A tool timeout is not a test result; inspect the exact container and its exit/log before retrying. Frontend commands are `npm.cmd test -- --run`, `npm.cmd run lint`, and `npm.cmd run build` from `frontend`.

An additional recovery copy is outside the repository:

`C:\Users\pochk\AppData\Local\Temp\seasonplan-paused-backend-20261125-103908`

It contains the in-scope tracked diff, Git reference/status, 257 untracked backend/frontend/docs files and the focused GREEN/RED container logs. It excludes protected user-artifact contents and is not a complete user-work backup. The repository remains the primary working copy. Do not blindly apply the diff to an already modified tree. The checkpoint documents in this repository were added after that recovery copy.

Retained query worker: `655ba350-4ea4-476a-a0d7-0538a9a3491d`, native model `openai-codex/gpt-6.2-sol`. A future agent may resume that child if retained and eligible, or use a clearly labelled fresh same-role continuation from this note. Do not restart historical workflow scripts: they can replay obsolete stages. Use mandatory subagents, one writer/Maven runner and actual TDD. After provider/runtime failure, report the state; do not silently switch providers or CLIs.

## 8. Suggested next-session request

> Continue from `docs/reviews/backend-delivery-resume-checkpoint.md`. First read the detailed query pause report. Resume the report-ownership regression at RED, retain all existing work and user edits, and finish the bounded-query slice without replaying completed phases. Use subagents and TDD, one writer and one Java 17 Maven runner. Then complete the pending integration and independent review steps. Do not claim a full current-source pass from historical results. Do not stage, commit or push.
