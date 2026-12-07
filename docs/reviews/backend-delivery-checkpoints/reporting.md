# UC5 reporting delivery

## Result

Implemented the reporting phase: immutable public commands/queries, actual JDBC storage, runtime wiring, authorized additive HTTP routes, owner-source adapters, CORRECTION initial completion, source-stale rejection, presentation versions, approved HTML/PDF exports and archive. ARCH14.7 contains actual interface and interaction diagrams. Independent review is required; this is not release acceptance for the entire UC1–UC5 roadmap.

Final actual Java17 `clean verify`: **624 tests, zero failures/errors/skips**, packaged Spring Boot JAR, **6m07s**, finished **2026-11-24T21:42:04Z**. This final run includes the last payload-identity guard and Cyrillic task-detail regression. No later production changes were made.

No frontend, scripts, Visual Paradigm, diagram/previews, .gitignore, Obsidian workspace, TestPlan or RiskList edits were made. No .env read, staging, commit, push or data destruction. Inherited work/operational code and migrations001–031 remain preserved. New migration is032.

## Actual contracts and implementation

- `reporting.api.SeasonReporting`: generate; immutable Presentation command; approve/complete; archive; history; version read; comparison; KPI query; version-specific approved export. Export byte arrays are defensively copied. CurrentActor is supplied by the trusted session adapter, not caller JSON.
- `SeasonReportingService`: production owner boundary, role/ownership checks, immutable presentation-only versions, explicit sequencing/KPI/comparison policy calls. Missing rules return503 REPORT_POLICY_UNAVAILABLE. Existing reporting permissions remain; no new permission matrix or recovery/cancellation rule was invented.
- `SeasonReportService`: original complete orchestration retained and wired. Approval rechecks actual current source data and blockers under the season transaction, appends the approved version and audit, and invokes lifecycle completion in the same transaction. Approval audit includes the selected sequencing-policy version. Legacy direct approval identifies educational-legacy-sequence-v1 explicitly; the production facade never selects it.
- `ReportPolicy` and `SeasonPlan.complete`: initial completion now permits ACTIVE **and CORRECTION**, as documented UC5 precondition requires. EMERGENCY remains excluded. Critical incidents, unfinished required work/corrections, ritual work and missing final facts remain blockers. Snapshot equality now includes materialRevision; no fabricated historical revision is supplied to old educational snapshots (legacy constructor uses -1).
- Public required contracts `RequiredTaskResults` and `CatalogVersionProvider` are in reporting.api. Original application.port names remain source-compatible aliases. `ReportSourceAdapters` implements them using WorkTaskQueries.requiredWork and SeasonQueries, not foreign repositories. Missing required categories are incomplete projections with deterministic identities, not fabricated completed tasks. Legacy COMPLETED tasks remain valid without a new narrative result. Catalog version is the season's pinned execution-rule version.
- Metrics, rituals, response facts and authoritative pollen usage remain owner API calls. Existing pollen durable operation code was not modified.
- `JdbcSeasonReportRepository`: owner-private persistent full snapshot serialization, durable history/version reads, append-only draft and approval representations, latest selection and archived-season comparison candidates. Reconstructing the adapter proves restart reads; no in-memory production report repository.
- `KpiPolicy`, `ComparisonPolicy`, `ReportSequencingPolicy`: explicit versioned owner ports, fail-closed runtime defaults. Approved policy implementations must be supplied as beans. Raw factual report generation/history/export does not invent KPI results. Existing numerical/horizon methods remain explicit educational compatibility code, not production facade choices.
- `ReportingConfiguration` wires real owners, repository, sources, exporter and unavailable policies in the single Spring/Maven application.

### Additive REST routes

All below `/season-plans/{plan}/reports`:
- POST root `{title}`: generation.
- POST `/presentation` `{sourceReportId,title}`: new presentation-only version.
- POST `/{report}/approve`: result approval/completion through configured sequencing authority.
- GET root: immutable history.
- GET `/versions/{version}`: version read, approved representation preferred.
- GET `/comparison`: configured comparison decision over archived candidates.
- GET `/versions/{version}/kpis`: configured KPI decision.
- GET `/versions/{version}/export?format=HTML` or PDF: approved snapshot attachment.
- POST `/archive`: archive with existing permission and approved latest revision.

Controllers require authentication. Existing session/CSRF and owner role/ownership checks remain. Invalid arguments return a sanitized400; missing policy returns503. No old route/payload was changed.

## Export and Unicode correction

PDFBox3.0.4 is justified by the explicit real-PDF requirement; no new runtime service. Dependency version is declared once. HTML is UTF-8 with escaped content. PDF uses an embedded Unicode-capable Liberation Sans font from PDFBox's licensed classpath resource, not host fonts or copied proprietary files. Width-based wrapping and pagination preserve Russian title and task-detail text. Unsupported glyphs fail explicitly rather than substitute data. PDFBox's bundled LICENSE/NOTICE retain the font licensing.

An initial exporter used Base14 Helvetica and codepoint substitution. Parent steering identified that defect. A real failing Cyrillic extraction/pagination regression was executed before changing production export. The final test extracts the complete long Cyrillic title and task detail, checks multiple pages and embedded fonts. No claim is based on fake PDF bytes. The old fixture exporter remains only in legacy unit-test fixtures.

## Forward schema032

`032-season-reports.sql` creates **season_report_versions**, preserving the old migration002 season_reports export table and all its data. Each draft and approval is immutable. Approval must match the stored draft exactly except status/approval actor/time, and cannot approve an older draft. Required JSON evidence keys and identity/version/title/status/season equality are checked. Runtime has explicit SELECT/INSERT only; UPDATE/DELETE/TRUNCATE are denied and protected by triggers. No sequence grants are needed.

The report append, approval audit, local season completion and completion audit share CommandTransaction. A PostgreSQL test injects completion-audit failure after prior writes and proves all report/state/audit effects roll back. Ordinary runtime/owner protection is not a superuser-proof guarantee. No historical report facts were backfilled.

## Actual RED/GREEN commands and results

All Maven runs used one process at a time, Windows PowerShell, actual cached Java17 image and timeout1200. Canonical executed wrapper:

```powershell
powershell.exe -NoProfile -Command 'docker run --rm -v X:\projects\seasonPlan:/workspace -v C:\Users\pochk\.m2:/root/.m2 -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" "-Dtest=SELECTION" test'
```

For whole builds, selection and `test` were replaced by `clean verify`. Actual cycles:

1. SeasonReportServiceTest#correctionCanCompleteInitially: RED because CORRECTION approval was rejected; smallest domain/report-policy changes; GREEN SeasonReportServiceTest11 tests. Before valid RED, a local Python decoding failure prevented test insertion and a selection ran0 tests; that attempt is NOT RED evidence.
2. ReportingDeliveryTest: RED missing public API, exporter, unavailable policy and PDF dependency. Implemented contracts/export; GREEN with SeasonReportServiceTest13 tests.
3. PostgresExecutionRepositoriesTest#reportingDraftHistorySurvivesRestartAndRejectsMutation: compile RED missing JDBC repository. Added JDBC/schema/grants/guards. First integration attempt exposed existing season_reports table; corrected new table name without changing history or data. GREEN1 test, restart read, immutability, runtime delete denial and transaction rollback.
4. ReportingHttpTest: compile RED missing controller. Added real transport; GREEN1 test.
5. ReportingDeliveryTest public-owner policy test: compile RED missing SeasonReportingService. Added owner/wiring/source adapters. First combined run exposed workflow imports of application ports; moved public required contracts to reporting.api with compatibility aliases, without weakening architecture guards. Next integration exposed multi-interface unavailable bean ambiguity; fixed default bean implementations. Combined GREEN21 tests: ReportingDeliveryTest, ReportingHttpTest, SeasonReportServiceTest, CapabilityDependencyTest, OwnerQueryBoundaryTest, PostgreSQL draft test.
6. PostgreSQL correctionReportingCompletesAtomicallyAndRejectsStaleSourcesThroughHttp GREEN1: actual repository/lifecycle/transaction + explicit test sequencing policy; current usage change rejects stale draft over HTTP; regenerated draft completes CORRECTION; restart approved snapshot and PDF parsing pass. Extended later with completion-audit rollback and frozen approval checks (included in final full run).
7. ReportingDeliveryTest#approvalSourceIncludesMaterialRevision: behavioral RED because different revisions produced equal source snapshots. Added revision component with legacy constructor; final focused/full GREEN.
8. First whole clean verify621 tests:1 failure, old DomainPoliciesTest approval-eligibility expectation still excluded CORRECTION. Updated that specific expected set to the approved UC5 behavior; no guard weakened.
9. Parent steering: ReportingDeliveryTest#pdfPreservesCyrillicAndPaginatesLongReportWithoutHostFonts RED with codepoint-substituted text. Implemented classpath embedded font and width wrapping. Fixed a Java character-literal editing error and the test regex's Java whitespace escape. ReportingDeliveryTest + DomainPoliciesTest GREEN29 tests. Later extended Cyrillic task-detail assertion is included in final624-test pass.
10. ReportingHttpTest#invalidReportInputHasSanitizedTransportError RED unhandled IllegalArgumentException. Added ReportingController to existing scoped validation advice. OperationalHttpSecurityTest included reporting authentication/CSRF/session actor/503 assertions and passed. Full GREEN624 at21:27:46Z (6m12s).
11. Added malformed stored report identity test: PostgreSQL draft-history test behavioral RED because payload without id could pass nullable SQL CHECK. Tightened required JSON keys and IS TRUE identity checks. An initial whole run failed migration parsing because JDBC interpreted the PostgreSQL question-mark operator; replaced it with jsonb_exists_all. No tests excluded.
12. **Final clean verify GREEN624 tests, zero failures/errors/skips, packaged JAR,6m07s, finished21:42:04Z.** Includes architecture/source guards, actual PostgreSQL migrations/runtime permissions, all original compatibility tests, operational/work/pollen suites and new reporting tests.
13. `git diff --check -- backend ARCH.md`: passed. `git diff --cached --name-only`: empty. Tracked migrations001–018 diff: empty. This writer made no edits to migrations019–031.

## Residual limits / next step

Approved KPI, comparison and result-confirmation/report-approval sequencing policies are not configured. Relevant decisions fail closed. No production formula, horizon or combined-confirmation authorization was invented. Exports contain approved stored factual sources, not invented KPIs. External pollen usage cannot be distributed-transaction locked; snapshot equality checks the received current version. Provider contracts remain unverified by this phase.

History currently loads owner version facts in memory; database-scale paging/load proof is not claimed. Font coverage is finite; unsupported glyphs explicitly fail. Notification recipients/triggers, identity directory, scheduled jobs, remaining earlier capability gaps, deployment, FreeBSD, backup and privileged-admin protection remain outside this reporting slice. No screens or load/deployment proof.

Recommended next step: independent acceptance review of this reporting slice, then continue the remaining approved backend roadmap. **No staged files: true.**

## Changed paths in this reporting phase

- ARCH.md
- backend/pom.xml
- backend/src/main/java/com/seasonplan/bootstrap/ReportingConfiguration.java
- backend/src/main/java/com/seasonplan/reporting/api/SeasonReporting.java
- backend/src/main/java/com/seasonplan/reporting/api/RequiredTaskResults.java
- backend/src/main/java/com/seasonplan/reporting/api/CatalogVersionProvider.java
- backend/src/main/java/com/seasonplan/reporting/api/ReportPolicyUnavailableException.java
- backend/src/main/java/com/seasonplan/reporting/application/SeasonReportingService.java
- backend/src/main/java/com/seasonplan/reporting/application/SeasonReportService.java
- backend/src/main/java/com/seasonplan/reporting/application/UnavailableReportPolicies.java
- backend/src/main/java/com/seasonplan/reporting/application/port/KpiPolicy.java
- backend/src/main/java/com/seasonplan/reporting/application/port/ComparisonPolicy.java
- backend/src/main/java/com/seasonplan/reporting/application/port/ReportSequencingPolicy.java
- backend/src/main/java/com/seasonplan/reporting/application/port/RequiredTaskResults.java
- backend/src/main/java/com/seasonplan/reporting/application/port/CatalogVersionProvider.java
- backend/src/main/java/com/seasonplan/reporting/application/port/SeasonReportRepository.java
- backend/src/main/java/com/seasonplan/reporting/domain/ReportPolicy.java
- backend/src/main/java/com/seasonplan/reporting/domain/SeasonReport.java
- backend/src/main/java/com/seasonplan/reporting/adapter/out/persistence/JdbcSeasonReportRepository.java
- backend/src/main/java/com/seasonplan/reporting/adapter/out/export/SnapshotReportExporter.java
- backend/src/main/java/com/seasonplan/season/domain/SeasonPlan.java
- backend/src/main/java/com/seasonplan/workflows/application/ReportSourceAdapters.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/ReportingController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleExceptionHandler.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/OperationalRequestExceptionHandler.java
- backend/src/main/resources/db/changelog/changes/032-season-reports.sql
- backend/src/main/resources/db/changelog/db.changelog-master.yaml

### Tests added or updated

- backend/src/test/java/com/seasonplan/lifecycle/service/ReportingDeliveryTest.java
- backend/src/test/java/com/seasonplan/lifecycle/service/ReportingHttpTest.java
- backend/src/test/java/com/seasonplan/lifecycle/service/SeasonReportServiceTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java
- backend/src/test/java/com/seasonplan/ritual/application/OperationalHttpSecurityTest.java
- backend/src/test/java/com/seasonplan/domain/DomainPoliciesTest.java
- backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java
