# UC-1–UC-3 planning and readiness delivery

## Result

Implemented the assigned planning phase. Independent acceptance review remains required. This is not a claim of release acceptance for the overall UC-1–UC-5 roadmap.

**Final clean verify:** Java 17.0.17, PostgreSQL 14 Testcontainers, **657 tests, zero failures/errors/skips**, 7m11s, completed **2026-11-25T08:00:46Z**. The final log reports `BUILD SUCCESS` and Spring Boot repackaging of `backend/target/seasonplan-backend-0.1.0-SNAPSHOT.jar`. Independently summed 126 Surefire XML suites (657/0/0/0). The manifest records `Build-Jdk-Spec: 17`, Boot `JarLauncher`, and `Start-Class: com.seasonplan.SeasonPlanApplication`. Final frontend tests: **55 passed** across 5 files; Vite build passed. The earlier 645-test external-data checkpoint was retained, not substituted for this result.

No `.env` read, staging, commit, push, provider switch, or Visual Paradigm/preview edits. Did not modify `.gitignore`, Obsidian workspace, TestPlan, RiskList, scripts, or any `arch_docs/diagrams` path. Retained migrations 001–035. `git diff --cached --name-only` produced no paths. `git diff --check` passed (only line-ending conversion notices from Git). Calendar OpenAPI JSON parsed. ARCH has one §14.8 and a new §14.9; its inventories distinguish the implemented work from remaining work.

## Actual contracts and behavior

- **Edit precondition:** the existing plan PATCH requires one strong quoted `If-Match` from the plan snapshot. Missing/malformed/stale requests return respectively `428 PLAN_EDIT_TOKEN_REQUIRED`, `400 PLAN_EDIT_TOKEN_INVALID`, and `412 PLAN_EDIT_TOKEN_STALE`. Server role and ownership remain enforced. `SeasonPlanning.updateDraft` takes the expected UUID. JDBC serializes the comparison and mutation under the plan lock; saved edit versions rotate on all plan writes, including no-op edits and state-only writes. `materialRevision` does not rotate on those changes. Reading a JDBC plan uses a consistent snapshot across its child tables. Plan JSON retains its existing 12 fields; GET/create/copy/PATCH carry the edit token in `ETag` with no-store. The existing frontend uses only the token attached to the loaded form snapshot; a separate GET cannot replace it. Older callers must fetch a new snapshot before editing.
- **Typed scope:** `SeasonDraft`, `SeasonFacts` and immutable material history carry the named `SeasonSchedule` (`seasonPeriod`, `launchWindow`, `completionWindow`). New request field `schedule` does not alter existing success JSON. Each named interval must have `start < end`. The code does not infer a time zone, the ordering between named intervals, or a meaning from legacy list position. Absence requires an approved `LegacyScheduleMapping` in production unless canonical legacy material is unchanged and already has a named schedule. Explicit dev/test accepts unclassified legacy material without creating fictitious schedule roles. A typed schedule is never silently dropped by an edit.
- **Window conflicts:** `SeasonWindowConflictPolicy` receives immutable subject and peer material/status while the JDBC advisory lock is held. Save, resubmit, verify, and approve use the configured version. JDBC plan writes take the same scope lock after locking an existing plan. The educational half-open/territory policy remains explicit in dev/test and is not a production authority. A PostgreSQL regression uses a test policy whose scope includes drafts and proves exactly one of two conflicting concurrent creates commits.
- **Material history and template use:** authorized GET `/season-plans/{id}/material-history` returns immutable revisions to the chief or owning planner (existing review-history authority). `SeasonTemplates`, provided through `SeasonPlanning`, adds POST `/season-plans/template-search` and POST `/season-plans/{id}/copy-draft`. An approved `SeasonTemplatePolicy` controls access and ranking; there is no default. The owner restricts candidates to permitted archived plans and rejects out-of-scope or duplicate rankings. Copy revalidates material and pins the current catalog; it creates a new owner, identity, DRAFT, revision and checklist and transfers no approval, funding, work, ritual or terminal evidence. Audit records the actual source and policy version.
- **Calendar acceptance:** `NaturalCalendarValidation` can return the `ReferenceData` receipt alongside findings. Production and configured dev/test use actual receipt identity, exact canonical scope (including schedule), provider contract/rule/snapshot version and validity, findings and the approved freshness version. Season acceptance appends the actual receipt link after the plan/material save in the same transaction. `SeasonCalendarStatus` locates only the approval-linked receipt for the current material revision; `ReferenceData.requireCurrent` rechecks the exact scope, current policy version, findings and validity without provider I/O or writes. No older row gains retrospective receipts. Standalone reference requests can still omit typed scope; the OpenAPI contract is explicitly proposed.
- **Readiness:** `SeasonalCatalogPolicy` supplies independently versioned season categories and roles; `ExecutionRuleSnapshot` pins that version. Production does not substitute educational or missing catalog provenance. `ComputedRitualReadinessChecker` collects current owner facts, `ReadinessEvaluation` makes the readiness decision, and the season owner writes the successful ready assessment and audit atomically with `RITUAL_READY`. The record preserves the approval-linked receipt, execution and catalog versions, actual funding observations, task and assignment facts, checklist, conditions, critical blocker facts and actor/time. GET readiness stays observational. Ritual start and success retain their existing current-fact checks under the plan lock and cannot use a previously ready row as authority. A regression proves a changed calendar decision blocks launch despite `RITUAL_READY`. Existing `VERIFIED`, reservation, conditions, role/assignment, legacy task completion and pollen durable-operation rules remain in force.

## Forward migrations

- **036 — season edit version.** Adds a non-null UUID edit version and explicit column-level runtime permissions. Existing rows get version identities only, not fabricated decision history.
- **037 — planning and readiness evidence.** Adds SELECT/INSERT-only runtime evidence tables with append-only update/delete/truncate triggers, material FKs, unique approval by revision, and receipt FKs. Both bindings require the exact plan revision/version/status/actor written in the same database transaction. Real calendar links require exact stored material scope, empty findings and valid provider interval. Readiness cannot substitute another approval receipt or omit a real linked receipt. There is no new sequence.

## Actual RED/GREEN and validation

All Maven runs used the following command form with a single Maven runner. For focused runs replace `clean verify` with `"-Dtest=SELECTION" test`:

```powershell
powershell.exe -NoProfile -Command 'docker run --rm --mount "type=bind,source=X:\projects\seasonPlan,target=/workspace" --mount "type=bind,source=C:\Users\pochk\.m2,target=/root/.m2" --mount "type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock" -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" clean verify 2>&1 | ForEach-Object { "$_" }; exit $LASTEXITCODE'
```

1. **RED token:** `LifecycleControllerTest#editRequiresTheExactSnapshotTokenAndRejectsReplay`, 1 test failed because missing `If-Match` returned 200 instead of 428. The frontend focused command `npm.cmd test -- --run src/features/seasonPlanning/SeasonPlanningPage.test.jsx` failed as intended after a test-encoding correction: another GET followed by PATCH sent no `If-Match`; expected the original snapshot token. The first intermediate Java attempt caught constructor/signature fixture updates; after correction the token assertions and PostgreSQL two-writer/restart test passed in the next mixed run.
2. **RED typed schedule/history/copy:** `LifecycleControllerTest,LifecycleAuthorizationSecurityTest,PostgresLifecyclePersistenceTest#concurrentEditsWithTheSameVersionCommitOnlyOneAndSurviveRepositoryRestart,SeasonQueryServiceTest,CapabilityDependencyTest`: 22 run; exactly the three new expectations failed. Invalid named schedule was silently accepted (200), material-history authorization route was absent (404), and copy-from-draft guard route was absent (404). Token/security/concurrency checks passed. Typed history and copy negative checks passed in the following mixed run.
3. **RED save conflict/readiness evidence:** `LifecycleControllerTest,SeasonPlanServiceTest#activeConflictScopeBlocksCreateAndEditBeforeSavingMaterial,PostgresLifecyclePersistenceTest`: 45 run; conflicting create raised no domain error and ready decision had no evidence table. Subsequent runs verified the real evidence append (one test-string mismatch was corrected), and save-time conflict tests passed.
4. **RED catalog and template policy:** `LifecycleControllerTest,SeasonPlanServiceTest,PostgresLifecyclePersistenceTest,DeploymentExecutionRulesTest,ReferenceBoundaryTest,CapabilityDependencyTest`: after a local compile correction, 79 run; production accepted educational catalog and template search returned 405 rather than unavailable. These two expectations passed after owner policy wiring. A further PostgreSQL run caught ambiguous JSONB subtraction in the scope guard; typed parentheses/casts corrected it, and the PostgreSQL receipt test passed.
5. **GREEN 145 focused:** `LifecycleControllerTest,LifecycleAuthorizationSecurityTest,SeasonPlanServiceTest,ComputedRitualReadinessCheckerTest,PollenFundingRevisionTest,PollenJournalPersistenceTest,PostgresLifecyclePersistenceTest,MaterialRevisionPersistenceTest,RuntimeDatabasePrivilegesTest,DeploymentExecutionRulesTest,ReferenceDataTest,CalendarHttpClientTest,CapabilityDependencyTest,ImmutableCommandContractTest,DomainDecisionPlacementTest`; 145/0/0/0, completed 2026-11-25T07:44:06Z. Includes concurrent stale edit, conflict-policy serialization, archive copy, mapping, accepted exact calendar linkage after restart, expiry, immutable evidence grants and architecture boundaries.
6. First whole run after these changes ran 657, with one existing work test fixture that attempted to create a new overlapping draft next to its already approved plan. Changed only that fixture's territory; its unapproved-task, role, assignment and audit behavior assertions were not relaxed. `MagicTaskServiceTest` then passed all 13, followed by final `clean verify` at 657/0/0/0 with packaged Java 17 JAR. Frontend `npm.cmd test -- --run` 55/55 and `npm.cmd run build` passed.

## Production prerequisites and residual limits

Supply approved `LegacyScheduleMapping` when legacy writes need mapping; supply versioned `SeasonWindowConflictPolicy`, `SeasonTemplatePolicy`, `SeasonalCatalogPolicy`, and `CalendarEvidencePolicy` as applicable. Configure a trusted HTTPS calendar origin and credentials; provider support, retention and service-level claims are not verified by stub tests. No policy formulas, conflict boundary, archive access/ranking criteria, time zone, or new launch authority were invented. A missing/expired approval receipt blocks launch; there is no automatic receipt renewal or invented refresh authorization. No generalized list/search pagination, notification role directory/reminders, pollen demand/amendment or operational CORRECTION/recovery commands were added by this phase. Existing reporting, work, metric imports and response phases remain scoped to their recorded checkpoints. Cross-plan lock contention, live provider interoperability and deployment/load/restore remain separate checks.

Recommended next step: independent acceptance review of the planning diff and evidence. Check deployment policy/provider readiness separately from code acceptance.

## Changed repository files in this phase

This list excludes retained changes from earlier phases and existing user edits. Existing regression fixtures below changed only for the new signatures, genuine snapshot precondition, or nonconflicting setup.

- `ARCH.md`
- `backend/src/main/java/com/seasonplan/bootstrap/DeploymentExecutionRules.java`
- `backend/src/main/java/com/seasonplan/bootstrap/LifecycleConfiguration.java`
- `backend/src/main/java/com/seasonplan/reference/adapter/out/configuration/ConfiguredExecutionRules.java`
- `backend/src/main/java/com/seasonplan/reference/adapter/out/fake/EducationalSeasonalCatalogPolicy.java`
- `backend/src/main/java/com/seasonplan/reference/api/CalendarRequest.java`
- `backend/src/main/java/com/seasonplan/reference/api/NaturalCalendarValidation.java`
- `backend/src/main/java/com/seasonplan/reference/api/ReferenceData.java`
- `backend/src/main/java/com/seasonplan/reference/application/CalendarValidationService.java`
- `backend/src/main/java/com/seasonplan/reference/application/ReferenceDataService.java`
- `backend/src/main/java/com/seasonplan/reference/application/port/NaturalCalendarClient.java`
- `backend/src/main/java/com/seasonplan/reference/application/port/SeasonalCatalogPolicy.java`
- `backend/src/main/java/com/seasonplan/reference/domain/ExecutionRuleSnapshot.java`
- `backend/src/main/java/com/seasonplan/reference/domain/SeasonalRequirementsCatalog.java`
- `backend/src/main/java/com/seasonplan/season/adapter/out/fake/EducationalSeasonWindowConflictPolicy.java`
- `backend/src/main/java/com/seasonplan/season/adapter/out/fake/InMemorySeasonPlanRepository.java`
- `backend/src/main/java/com/seasonplan/season/adapter/out/persistence/JdbcSeasonPlanRepository.java`
- `backend/src/main/java/com/seasonplan/season/api/PlanningPolicyUnavailableException.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonCalendarStatus.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonDraft.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonFacts.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonPlanning.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonReadiness.java`
- `backend/src/main/java/com/seasonplan/season/api/SeasonTemplates.java`
- `backend/src/main/java/com/seasonplan/season/api/StalePlanEditException.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonCalendarEvidence.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonFactMapper.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonPlanService.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonPlanningFacade.java`
- `backend/src/main/java/com/seasonplan/season/application/ServiceSupport.java`
- `backend/src/main/java/com/seasonplan/season/application/port/LegacyScheduleMapping.java`
- `backend/src/main/java/com/seasonplan/season/application/port/SeasonPlanRepository.java`
- `backend/src/main/java/com/seasonplan/season/application/port/SeasonTemplatePolicy.java`
- `backend/src/main/java/com/seasonplan/season/application/port/SeasonWindowConflictPolicy.java`
- `backend/src/main/java/com/seasonplan/season/domain/MaterialParameters.java`
- `backend/src/main/java/com/seasonplan/season/domain/PlanningAcceptance.java`
- `backend/src/main/java/com/seasonplan/season/domain/ReadinessEvidence.java`
- `backend/src/main/java/com/seasonplan/season/domain/SeasonPlan.java`
- `backend/src/main/java/com/seasonplan/season/domain/SeasonPlanPolicy.java`
- `backend/src/main/java/com/seasonplan/season/domain/SeasonWindowCandidate.java`
- `backend/src/main/java/com/seasonplan/shared/domain/SeasonSchedule.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleApiModels.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleController.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleExceptionHandler.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/PlanEditPrecondition.java`
- `backend/src/main/java/com/seasonplan/workflows/application/ComputedRitualReadinessChecker.java`
- `backend/src/main/resources/db/changelog/changes/036-season-edit-version.sql`
- `backend/src/main/resources/db/changelog/changes/037-season-planning-evidence.sql`
- `backend/src/main/resources/db/changelog/db.changelog-master.yaml`
- `backend/src/main/resources/openapi/calendar-v1-proposed.json`
- `backend/src/test/java/com/seasonplan/domain/DomainPoliciesTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/api/LifecycleControllerTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/config/DeploymentExecutionRulesTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/MaterialRevisionPersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PollenJournalPersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresLifecyclePersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/ComputedRitualReadinessCheckerTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/MagicTaskServiceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenFundingRevisionTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/PollenReservationBoundaryTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/ReportingDeliveryTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonPlanReviewValidationTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonPlanServiceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonPlanTestFixture.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonQueryServiceTest.java`
- `frontend/src/api/lifecycleApi.js`
- `frontend/src/features/seasonPlanning/SeasonPlanningPage.jsx`
- `frontend/src/features/seasonPlanning/SeasonPlanningPage.test.jsx`
