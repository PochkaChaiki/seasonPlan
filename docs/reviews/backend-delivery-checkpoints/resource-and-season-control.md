# Resource and operational season control delivery

## Result

Implemented the assigned backend slice. The final actual Temurin 17.0.17 `clean verify` passed **666 tests, zero failures/errors/skips** in **11:04**, finishing at **2026-11-25T08:59:15Z**. It packaged `backend/target/seasonplan-backend-0.1.0-SNAPSHOT.jar`. An independent XML sum found 128 Surefire suites and the same totals. The JAR manifest reports `Build-Jdk-Spec: 17`, Spring Boot `JarLauncher` and `com.seasonplan.SeasonPlanApplication` as the start class. PostgreSQL tests used PostgreSQL 14 Testcontainers. This is a resource/operational phase result, not release acceptance for wider UC-1–UC-5 scope. Earlier work, operational, reporting, external data and planning checkpoints are retained.

## Implemented boundaries

- **Pollen demand:** `PollenResources` submits a revision-bound calculation with a stable operation key and existing reservation-request permission. `PollenDemandPolicy` receives immutable current plan and archive facts. Consumer-owned `PollenDemandHistory` is supplied by workflow `ArchivedPollenDemandHistory` using season queries and reporting’s new internal `ApprovedReportEvidence`; no `pollen -> reporting` source dependency or foreign repository access. The owner rejects non-positive/unversioned results, persists exact input/output/actor/time and appends audit atomically. Exact replay returns captured evidence, not a recalculation against new history. The HTTP response reports the archived input count without exposing archived plan data. No formula or required historical scope was invented.
- **Views and HTTP:** POST `/season-plans/{id}/pollen-demand`, GET `/season-plans/{id}/pollen-resources`, GET `/pollen-capacity`, GET `/season-plans/{id}/pollen-operations/{operationId}`, and POST `/season-plans/{id}/pollen-reservations/{reservationId}/amend`. The local operation view does not call the Tree or settle anything; the resource view separates a latest agreement from authoritative confirmed funding and exposes binding revision and uncertainty. Existing plan-keyed usage, reconciliation, reservation and consumption routes/JSON remain; provider capacity and usage remain authoritative. No GET creates a funding binding.
- **Amendment:** versioned `PollenAmendmentPolicy` and trusted optional `PollenAmendmentClient` require a current bound pending agreement, changed positive integer grams, a reason, supported mode and provider compare-and-set semantics. In-place pending amendment preserves identity; atomic pending replacement requires a new identity and retirement of the old one in the same provider action. The owner pins policy/capability versions, provider nonce and payload in the existing journal before dispatch. It dispatches outside the transaction once. Exact pending receipt correlation is checked before durable receipt and local application. Unknown, malformed, generic 404 or empty lookup does not settle uncertainty or allow another mutation. The old agreement cannot be independently confirmed after a proven replacement. No ordinary reservation POST, release endpoint or compensation behavior was inferred. Confirmed agreements cannot be amended through this boundary.
- **Warnings:** `PollenConsumptionWarningPolicy` is selected before a new dispatch and its version is pinned in the immutable consumption intent. Notice evaluation uses the authoritative durable receipt and pinned version; outbox, audit and local application share a transaction. The educational thresholds are explicit fixture/dev/test policy only. Missing policy blocks new provider access. Legacy undecided intent has no fabricated version; it needs a configured legacy local-application policy when applicable.
- **Operational season:** `OperationalSeasonControl` accepts `ENTER_CORRECTION`, `STABILIZE`, `RESUME`, `RECOVER_TO_ACTIVE`, `RECOVER_TO_CORRECTION`, and `CANCEL` through POST `/season-plans/{id}/operational-decisions`. Session actor, current edit snapshot, command key and reason are required. `OperationalSeasonEvidence` comes from metric, response, ritual and (for cancellation) pollen owner APIs through `OperationalSeasonEvidenceSource`. `OperationalSeasonPolicy` owns authorization, evidence sufficiency and freshness. Stabilization is non-mutating evidence. Resume/recovery require a same-plan stabilization receipt, unchanged decision state/token and evidence; unresolved critical incidents block recovery. Emergency recovery into operational work needs prior successful activation and no running ritual. Cancellation requires affirmative provider clearance, no unresolved local resource operations, no running ritual or critical incident, and policy approval. No remote release is invoked. Terminal freeze and existing readiness checks remain.
- **Emergency restrictions:** `EmergencyRestrictions` uses `EmergencyRestrictionPolicy` on actual new reservation mutations, ritual event recording and work start/completion (including legacy task PATCH completion). Allowed mitigation has an audit entry in the producer transaction. Critical incident registration still enters EMERGENCY through the existing atomic path. Closing an incident cannot automatically restore a season. Diagnostic reads, incident/correction handling and ritual failure remain available; ritual start, successful completion and consumption cannot bypass their existing emergency guards. Work still requires confirmed compatible assignments and catalog/status validation; no historical narrative results were added.
- **Runtime/architecture:** `OperationalControlConfiguration`, `LifecycleConfiguration`, and `ReportingConfiguration` assemble real owner services, JDBC, workflow adapters and policy defaults that fail closed. Controller tests prove authenticated session/CSRF and session actor use. `ARCH.md` has one §14.8 heading and §14.10 records the real contracts, limits, interaction sequences and dependency direction. No additional frontend or Visual Paradigm changes.

## Forward migrations

- **038:** append-only operational season receipts, material and same-plan stabilization FKs, scope/result/state and current plan write guards, SELECT/INSERT-only runtime grants, update/delete/truncate guards.
- **039:** append-only demand receipts with matching plan/revision/actor/result evidence, narrow grants, and protection triggers. Expands the existing pollen journal to accept versioned amendment evidence and checks current original binding and exact replacement lineage. Existing immutable/uncertainty protections remain in place.
- **040:** expands the audit action check for `SEASON_OPERATIONAL_DECISION`, `EMERGENCY_OPERATION_AUTHORIZED`, `POLLEN_DEMAND_CALCULATED`, and `POLLEN_RESERVATION_AMENDED`, retaining all prior actions and privileges. Does not backfill business evidence. Earlier migrations were not rewritten.

## Actual RED, GREEN and integration checks

Single Maven process at a time, with the following PowerShell form. For a focused run replace `clean verify` with `"-Dtest=SELECTION" test`:

```text
powershell.exe -NoProfile -Command 'docker run --rm --mount "type=bind,source=X:\projects\seasonPlan,target=/workspace" --mount "type=bind,source=C:\Users\pochk\.m2,target=/root/.m2" --mount "type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock" -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" clean verify 2>&1 | ForEach-Object { "$_" }; exit $LASTEXITCODE'
```

1. **RED before production implementation:** `OperationalSeasonControlTest,PollenResourcesTest` failed in test compilation for the absent decision, demand and amendment APIs. The tests define exact recovery/replay and invalid positive/versioned input behavior. After adding the implementations the new unit tests and boundary guards passed. Intermediate compile correction and PostgreSQL validation caught an ambiguous `OLD` alias in the forward binding trigger; corrected it without changing the previous migration.
2. **Focused GREEN:** `Pollen*Test,OperationalSeasonControlTest,OperationalHttpSecurityTest,EmergencyTransitionTest,SeasonPlanStatusTest,CapabilityDependencyTest,ImmutableCommandContractTest,OwnerQueryBoundaryTest` passed **136/0/0/0** at **08:29:35Z** before final receipt/audit refinements. Kept the original pollen safety, durability, receipt-before-local-application, funding-revision, rollback and concurrent dispatch assertions.
3. **First integration RED:** whole `clean verify` ran **666** tests with one error: a pre-existing PostgreSQL integration fixture expected to complete a task during EMERGENCY without a restriction policy. Added a narrow test-only policy for its original allowed case, denial for a different category and an audit assertion. No old requirement assertion was removed. The focused reproduction then reached audit and failed on the existing action check; appended migration 040 and used real JDBC audit in the new restricted-role PostgreSQL tests.
4. **Final focused GREEN:** `PollenJournalPersistenceTest,PostgresLifecyclePersistenceTest#configuredReadinessRitualAndCriticalMonitoringRunEndToEndAgainstPostgres,OperationalSeasonControlTest,PollenConsumptionSafetyTest`: **32/0/0/0** at **08:48:02Z**. Covers scope/receipt validation, exact lookups, generic 404 preserving uncertainty, outside-transaction mutation, no duplicate dispatch, changed replay, immutable evidence, current revision, warning version/reconciliation, locked edit-token competition, audit rollback, authorized/denied mitigation, cancellation clearance and terminal freeze. Tests use mock provider capability behavior, not a live provider.
5. **Final integration GREEN:** full Java 17 `clean verify`: **666/0/0/0**, repackaged JAR, **08:59:15Z**. XML sum and manifest inspected independently. `git diff --check -- ARCH.md backend` completed without whitespace errors (existing CRLF warnings only). `git diff --cached --name-only` was empty. No Maven/test containers remained. Frontend was unchanged in this slice; no new frontend run claimed.

## Remaining limits / independent review

- Supply approved `PollenDemandPolicy`, `PollenAmendmentPolicy`, `PollenConsumptionWarningPolicy`, `OperationalSeasonPolicy`, and `EmergencyRestrictionPolicy` before enabling their affected production decisions. There is no approved production formula, emergency permissions matrix, recovery policy, or cancellation authority in this delivery. Explicit CORRECTION admission consumes owner evidence and policy; no new automatic transition or HIGH-to-EMERGENCY rule was inferred. Return-to-preparation or late-data exceptions remain unspecified.
- The shipped HTTPS Tree client has no verified exact-consumption absence, amendment, replacement, release or cancellation-clearance capability. These operations stay unavailable where the required evidence/capability is missing; policy approval alone cannot make them work. An unknown may remain unresolved indefinitely. No live protocol, stock behavior, provider interoperability, throughput, backup/restore or production rollout is certified. Archive/evidence collection is not general pagination or load proof.
- Independent acceptance review is required. Wider audit/dashboard/list APIs and identity-backed notification delivery remain separate from this phase. No `.env`, user scripts, `.gitignore`, archived test artifacts, Obsidian workspace, Visual Paradigm material or diagram tooling were edited. No files staged, committed or pushed.

## Changed repository paths (this phase only)
- `ARCH.md`
- `backend/src/main/java/com/seasonplan/audit/api/AuditAction.java`
- `backend/src/main/java/com/seasonplan/bootstrap/LifecycleConfiguration.java`
- `backend/src/main/java/com/seasonplan/bootstrap/OperationalControlConfiguration.java`
- `backend/src/main/java/com/seasonplan/bootstrap/ReportingConfiguration.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/fake/EducationalPollenWarningPolicy.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/fake/InMemoryPollenIntentRepository.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/persistence/JdbcPollenDemandReceipts.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/persistence/JdbcPollenIntentRepository.java`
- `backend/src/main/java/com/seasonplan/pollen/api/PollenPolicyUnavailableException.java`
- `backend/src/main/java/com/seasonplan/pollen/api/PollenResources.java`
- `backend/src/main/java/com/seasonplan/pollen/application/PollenOperationsFacade.java`
- `backend/src/main/java/com/seasonplan/pollen/application/PollenResourcesService.java`
- `backend/src/main/java/com/seasonplan/pollen/application/PollenService.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenAmendmentClient.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenAmendmentPolicy.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenConsumptionWarningPolicy.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenDemandHistory.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenDemandPolicy.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenDemandReceipts.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenIntentRepository.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenTreeClient.java`
- `backend/src/main/java/com/seasonplan/pollen/domain/ConsumptionIntent.java`
- `backend/src/main/java/com/seasonplan/pollen/domain/PollenIntent.java`
- `backend/src/main/java/com/seasonplan/pollen/domain/ReservationBinding.java`
- `backend/src/main/java/com/seasonplan/reporting/api/ApprovedReportEvidence.java`
- `backend/src/main/java/com/seasonplan/ritual/application/RitualService.java`
- `backend/src/main/java/com/seasonplan/season/adapter/out/persistence/JdbcOperationalSeasonReceipts.java`
- `backend/src/main/java/com/seasonplan/season/api/EmergencyRestrictions.java`
- `backend/src/main/java/com/seasonplan/season/api/OperationalPolicyUnavailableException.java`
- `backend/src/main/java/com/seasonplan/season/api/OperationalSeasonControl.java`
- `backend/src/main/java/com/seasonplan/season/application/EmergencyRestrictionService.java`
- `backend/src/main/java/com/seasonplan/season/application/OperationalSeasonControlService.java`
- `backend/src/main/java/com/seasonplan/season/application/port/EmergencyRestrictionPolicy.java`
- `backend/src/main/java/com/seasonplan/season/application/port/OperationalSeasonEvidence.java`
- `backend/src/main/java/com/seasonplan/season/application/port/OperationalSeasonPolicy.java`
- `backend/src/main/java/com/seasonplan/season/application/port/OperationalSeasonReceipts.java`
- `backend/src/main/java/com/seasonplan/season/domain/OperationalSeasonRules.java`
- `backend/src/main/java/com/seasonplan/season/domain/SeasonPlan.java`
- `backend/src/main/java/com/seasonplan/season/domain/SeasonPlanStatus.java`
- `backend/src/main/java/com/seasonplan/work/application/MagicTaskService.java`
- `backend/src/main/java/com/seasonplan/work/application/WorkExecutionService.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleExceptionHandler.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/PollenResourceController.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/SeasonControlController.java`
- `backend/src/main/java/com/seasonplan/workflows/application/ArchivedPollenDemandHistory.java`
- `backend/src/main/java/com/seasonplan/workflows/application/OperationalSeasonEvidenceSource.java`
- `backend/src/main/resources/db/changelog/changes/038-operational-season-receipts.sql`
- `backend/src/main/resources/db/changelog/changes/039-pollen-resource-evidence.sql`
- `backend/src/main/resources/db/changelog/changes/040-resource-and-season-audit-actions.sql`
- `backend/src/main/resources/db/changelog/db.changelog-master.yaml`
- `backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/domain/SeasonPlanStatusTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PollenConsumptionPersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PollenJournalPersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresLifecyclePersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/ExecutionTestFixture.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenConsumptionSafetyTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenDurableCommandTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenReservationBoundaryTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenTestServices.java`
- `backend/src/test/java/com/seasonplan/pollen/application/PollenResourcesTest.java`
- `backend/src/test/java/com/seasonplan/ritual/application/OperationalHttpSecurityTest.java`
- `backend/src/test/java/com/seasonplan/season/application/OperationalSeasonControlTest.java`
