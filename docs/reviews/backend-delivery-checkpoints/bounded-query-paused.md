# Bounded queries and dashboard — paused checkpoint

**Status: BLOCKED — intentional user-requested pause.** Stopped at the first safe point. No production edits, refactors, new tests or replacement runs were started after the stop instruction. This is a managed handoff, not acceptance or a release claim. The parent owns the separate repository restart note.

## Completed and retained

The additive read slice is implemented. It passed focused Java 17/PostgreSQL 14 tests before the later retained report-read authorization RED. `ARCH.md` §14.12 records the implemented routes, owner interfaces and runtime interaction diagrams.

- `SeasonBrowseQueries` supports exact season UUID or literal case-insensitive season-type prefix, and status, territory and persisted creator/last-editor filters. It returns a lightweight season summary. The material history page keeps the Chief/planner-owner rule.
- `WorkTaskQueries` pages by task status, required talent and current participant ID, excluding superseded assignments from the assignee match. The legacy `/task-search` still returns an array with its original parameters and signed UUID order, but now filters and limits rows in SQL. The overdue view excludes completed and cancelled tasks.
- `IncidentQueries` pages severity/status; `ResponseHistoryQueries` pages immutable operation history with an optional incident filter. `MetricHistoryQueries` reads a single SQL page joined to measurement evidence, with metric/territory/time filters. It does not calculate new scores or backfill missing evidence. A noncanonical legacy metric or incident produces the explicit conflict on the affected new read.
- `ReportHistoryQueries` returns version metadata (not entire snapshots). It uses the existing reporting role/owner rule with UUID ownership for HTTP-created seasons, and non-UUID creator strings for legacy username ownership. `AuditQueries` and its existing authorized `/audit-log` route are retained; 043 adds sort/filter indexes for plan and action queries.
- New HTTP routes require an active session account. Most pages default to 50, with limit 1–100 and offset 0–100,000. Fixed owner SQL clauses bind user values and fetch `limit + 1`; stable tie-breakers and `hasMore` do not require loading all rows. Old routes and success JSON remain; no command or plan-edit-token logic was changed.
- `BoundedReadConfiguration` wires owner JDBC queries, the reporting and work query services, and a read-only repeatable-read `SeasonDashboard` over owner APIs. The dashboard returns persisted season status, operational incident and overdue task pages, a critical-incident existence flag, and the latest stored observation for each catalog metric key. There are no provider calls or state writes. It exposes local applied reservation receipts for the current material revision, local exact-event consumption amounts summed in PostgreSQL, read `asOf`, and separate unresolved reservation and consumption flags. No local amount is live stock or funding. No formula, risk score, permission matrix or provider behavior was added.

## Schema

`043-bounded-read-indexes.sql` is included after 042. It is index-only (no data/evidence rewrite, tables, grants or new privileges). PostgreSQL applied it successfully in the focused run: 78 total Liquibase change sets. Migrations 001–042 are unchanged by this phase. There is no production deployment proof.

## Actual verification

One Maven runner at a time, using the actual Temurin 17.0.17 image and the prescribed Windows bind mounts:

```powershell
powershell.exe -NoProfile -Command 'docker run -d --name RUN_NAME --mount "type=bind,source=X:\projects\seasonPlan,target=/workspace" --mount "type=bind,source=C:\Users\pochk\.m2,target=/root/.m2" --mount "type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock" -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" "-Dtest=SELECTION" test'
```

1. **Behavioral RED** `seasonplan-query-red` (`fda23bf41120287d5493f9359ecde702142eb2275d99c79588cd1dfefa283ff2`), exit 1 at **10:20:27Z**. Selection: `PostgresLifecyclePersistenceTest#seasonSearchUsesLiteralFiltersStablePagesAndActiveSession+taskAndMeasurementPagesReadBoundedRowsAndDashboardUsesLocalEvidence+responseAndReportHistoryPageHonorScopeAndReportPermissions`. Three tests failed as expected: season search hit the legacy UUID mapping and returned 400 instead of the expected inactive-user 403; the other two tests hit missing task/history routes (404 instead of 200).
2. **Focused GREEN** `seasonplan-query-green` (`0d599c900602b0287b86731fc662a3eef7accea7d8e7db2340ac24abc37b3c4e`), exit 0 at **10:31:26Z**, 3m35s. Selection: `PostgresLifecyclePersistenceTest#seasonSearchUsesLiteralFiltersStablePagesAndActiveSession+taskAndMeasurementPagesReadBoundedRowsAndDashboardUsesLocalEvidence+responseAndReportHistoryPageHonorScopeAndReportPermissions+dashboardShowsAppliedPollenReceiptsWithoutAssertingLiveStock,CapabilityDependencyTest,OwnerQueryBoundaryTest,ArchitectureBoundaryTest,ImmutableCommandContractTest`. **18 tests, zero failures/errors/skips.** This includes four Spring/MockMvc/PostgreSQL tests: auth and season ties/literal filters; more than 1,000 tasks and observations; stored assessment and missing evidence; response/report filters/pages; unknown plan; and dashboard observer-only evidence/no provider calls. It also includes 14 architecture tests, including the new immutable-query-contract guard.
3. **Not a result:** `seasonplan-query-auth-red` (`95b0ecc510eb896b90fc0c27b2280ab627fe7eb83578168808c0298ae4fc0f2e`) exited 0 at 10:34:00Z but executed **0 tests**. The edit script had failed to read a UTF-8 source file before adding the tests. This run is neither RED nor GREEN evidence.
4. **Current RED** `seasonplan-query-auth-red2` (`89c92f863f7ae61eca2486fd76ccfeb5be625bdb66a3c69c77404cb23ab98ef0`), exit 1 at **10:36:34Z**, 2m11s. Selection: `ReportingDeliveryTest#reportReadUsesAccountUuidWhenCreatorIsAnAccount+reportReadDoesNotTreatAnAccountUuidAsAnotherUsersUsername`. **2 tests, 1 failure, 1 error, 0 skipped.** In retained `SeasonReportingService.read`, an actual UUID owner with a different username was denied. A different account whose username equals the stored creator UUID reached repository history instead of being denied; the test's preexisting in-memory fixture then threw `UnsupportedOperationException` because it does not implement `history`. Both regressions remain in the worktree. No production fix was started. The wait wrapper timed out; the exact container was inspected and had already exited, so no replacement run is in progress.
5. **Latest full verify is historical only:** `seasonplan-identity-final` (`e0259efebe93b63d3b0bb5fe707a0c4116e79bdf65d488a6c78f7be25609464e`), `mvn -B "-Dapi.version=1.44" clean verify`, 676/0/0/0 and packaged JAR at **10:08:38Z**, before this phase. No `clean verify` has run for migration 043/current sources. No frontend changed or was tested in this phase.

All Docker timestamps are UTC on 2026-11-25. `docker ps -q` was empty at handoff. The exited named containers retain their exact Maven invocation and logs. The current checkout is **not green as a whole**, due to the confirmed retained RED tests. `git diff --check -- ARCH.md backend` exited 0 (line-ending warnings only); `git diff --cached --name-only` was empty and `git diff --cached --quiet` exited 0.

## Exact files changed or added in this phase

Existing files changed (some already held earlier-phase edits):

- `ARCH.md`
- `backend/src/main/java/com/seasonplan/bootstrap/LifecycleConfiguration.java`
- `backend/src/main/java/com/seasonplan/reporting/adapter/out/persistence/JdbcSeasonReportRepository.java`
- `backend/src/main/java/com/seasonplan/response/adapter/out/persistence/JdbcMagicIncidentRepository.java`
- `backend/src/main/java/com/seasonplan/response/adapter/out/persistence/JdbcResponseHistoryRepository.java`
- `backend/src/main/java/com/seasonplan/shared/adapter/out/persistence/ExecutionJdbcSupport.java`
- `backend/src/main/java/com/seasonplan/work/adapter/out/persistence/JdbcMagicTaskRepository.java`
- `backend/src/main/java/com/seasonplan/work/api/WorkTaskQueries.java`
- `backend/src/main/java/com/seasonplan/work/application/WorkTaskQueryService.java`
- `backend/src/main/resources/db/changelog/db.changelog-master.yaml`
- `backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresLifecyclePersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/ReportingDeliveryTest.java` (new RED cases only; last source change)

New files:

- `backend/src/main/java/com/seasonplan/bootstrap/BoundedReadConfiguration.java`
- `backend/src/main/java/com/seasonplan/monitoring/adapter/out/persistence/JdbcMetricHistoryQueries.java`
- `backend/src/main/java/com/seasonplan/monitoring/api/MetricHistoryQueries.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/persistence/JdbcLocalPollenQueries.java`
- `backend/src/main/java/com/seasonplan/pollen/api/LocalPollenQueries.java`
- `backend/src/main/java/com/seasonplan/reporting/api/ReportHistoryQueries.java`
- `backend/src/main/java/com/seasonplan/reporting/application/ReportHistoryService.java`
- `backend/src/main/java/com/seasonplan/reporting/application/port/ReportHistoryRepository.java`
- `backend/src/main/java/com/seasonplan/response/api/IncidentQueries.java`
- `backend/src/main/java/com/seasonplan/response/api/ResponseHistoryQueries.java`
- `backend/src/main/java/com/seasonplan/season/adapter/out/persistence/JdbcSeasonBrowseQueries.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonBrowseQueries.java`
- `backend/src/main/java/com/seasonplan/shared/adapter/out/persistence/JdbcPage.java`
- `backend/src/main/java/com/seasonplan/shared/application/QueryPage.java`
- `backend/src/main/java/com/seasonplan/work/application/port/TaskPageRepository.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/BoundedReadController.java`
- `backend/src/main/java/com/seasonplan/workflows/application/SeasonDashboard.java`
- `backend/src/main/resources/db/changelog/changes/043-bounded-read-indexes.sql`

This report is outside the repo at the assigned managed output path. No files were staged, committed, pushed or reverted. No `.env` was read. No frontend, `.gitignore`, `arch_docs/.obsidian/workspace.json`, `arch_docs/TestPlan.md`, `arch_docs/RiskList.md`, `scripts/`, or `arch_docs/diagrams/` files were edited by this phase. Pre-existing status entries for protected paths remain in place.

## Resume only if the user authorizes continuation

1. Read this checkpoint and the retained container logs. The runnable query slice is present, including 043; do not replay it or rewrite earlier migrations. There is no pending container to resume.
2. The pending report-read defect is evidenced by `seasonplan-query-auth-red2`. Correct the RED fixture in `ReportingDeliveryTest.reportReads` to use a `SeasonReportRepository` mock that implements the `history` return (e.g. an empty list). Retain both assertions. For the smallest production fix, share the report read owner check between `ReportHistoryService` and the retained `SeasonReportingService` read methods: check the established role first; compare canonical creator UUIDs only to `CurrentActor.userId()` and non-UUID legacy creators to the existing username convention. Do not treat a matching username as ownership of a canonical UUID. Keep command permissions/actor evidence and array/response shapes unchanged; the presentation command currently calls the private `read` helper, so retain its pre-existing command check separately if extracting a shared read check. No such production edit is in this checkpoint.
3. Run the focused authorization regressions and the PostgreSQL/owner-boundary checks to GREEN. Run one full Java 17 `mvn -B "-Dapi.version=1.44" clean verify` using the same Docker bindings and no source edits during the runner. Verify the exact exit, test totals, JAR and migration output. Independent review remains pending; do not launch it from this paused step.
4. Preserve the previous fail-closed production policy gates and provider configuration requirements. No verified live Tree capability, UI completion, NFR measurement, rollout, FreeBSD, restore or release acceptance is implied. Offset pages are stable only while the relevant data stays unchanged; the dashboard pollen total is only local evidence.
