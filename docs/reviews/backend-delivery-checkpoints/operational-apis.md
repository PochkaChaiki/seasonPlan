# Operational module delivery

## Result

Implemented ritual, metric ingestion and manual response owner/API/runtime/HTTP slices and safe pollen execution transport. Final Java17 `clean verify`: **613 tests, zero failures/errors/skips**, packaged JAR, 5m44s, finished2026-11-24T20:16:58Z. Independent review is required. This does not complete the later UC1-UC5 roadmap.

No frontend, Visual Paradigm, diagram-tooling, scripts or protected user-document paths were changed. Repository changes are code and ARCH.md only. No .env reads, staging, commits or pushes. Work code/migrations001-026 were preserved. ARCH14.1/14.6 now identify actual operational interfaces and remaining mission work, with interface and interaction diagrams.

## Provided and required contracts

- `RitualCommands`: immutable Start/Started, ProtocolEvent, Finish; trusted actor passed separately. `RitualCommandService` wraps real ritual engine and durable private start repository. Exact operation/actor replay returns original participant/revision/sanction/session receipt after later events/failure. STARTED launch acceptance is separate from full-session SUCCESS/FAILED. `RitualAuthority` defaults unavailable. Success checks current revision and invokes authority with current season/session and original sanction **inside the season transaction**. Existing readiness/event/participant/emergency guards remain. Failure diagnostics need no invented success authority. Actual protocol actors persist; historical unknown actors remain null. Finish audit includes session/outcome/policy or diagnostic provenance and trusted actor. Legacy direct service completion is explicitly educational in audit; HTTP uses guarded facade.
- `MetricIngestion`: immutable territory/source/event/source-version/key/unit/value/observed-time input, defensively copied bounded1-500 import, immutable measurement/receipt facts and history. Private evidence repository persists actual receipt time/actor, target revision, rule version and policy version. Exact replay retains original assessment/receipt; changed observation/provenance fails. Historical receipt evidence is not fabricated.
- `MetricAssessmentPolicy`: explicit approved formula/classification, target/source trust and responsible-owner port; unavailable production default. New assessments preserve score and independent deviation/critical classification in JDBC. Legacy educational formula tests remain intact. A test classifies score0.1 as critical, proving old numerical thresholds are not silently used. Critical decisions require CRITICAL incident plus alert. Observation/evidence, incident/action, emergency, audit and outbox share the season transaction. Invalid import rolls back earlier observations and effects.
- `ResponseCommands`: response-specific immutable command union/history, not a generic workflow engine. REGISTER, CLASSIFY, UPDATE_DETAILS, CREATE_CORRECTION, PROGRESS, RESOLVE, REOPEN use actual owner services. Complete operation/actor replay is durable. Linked incident/action plan identity is checked under lock. Original opening descriptions stay immutable; descriptive amendments are append-only history overlaid by current incident query. Existing correction transitions/ownership and linked-work resolution guards remain. No automatic recovery follows closure/reduction.
- `ResponseOperationPolicy`: required approved classification, responsible identity/reachability, mitigation, dangerous-transition and operation authority; unavailable default. No permission/cancellation/recovery rules or fake success adapter were invented.
- All private JDBC repositories remain with owners; bootstrap wires new facades/ports. Controllers use owner APIs and CurrentActorProvider only. Session/CSRF and identity gates remain. Missing policies return explicit503 codes; invalid operational arguments return sanitized400.
- Pollen HTTP delegates to existing `PollenOperations`; no provider/durable dispatch code changed. Correct usage route is **GET /season-plans/{id}/pollen-usage**. Additive POST /season-plans/{id}/pollen-consumption and /pollen-consumption-operations/{id}/reconcile. Existing /pollen-operations/{id}/reconcile remains. Real-owner regression uses distinct plan/reservation IDs and proves unresolved-plan evidence blocks summary before provider access. Outbox-before-spend, uncertainty, reconciliation and current-material funding protections remain intact.

All ritual/metric/response routes and required ports are listed in ARCH14.6. No arbitrary season status setter was added.

## Forward migrations

027: immutable ritual start identity/session/actor/revision/sanction/policy receipts and grants/guards.
028: nullable historical protocol actor; existing append-only guards cover it.
029: persisted measurement assessment/provenance and narrow runtime grants/immutability.
030: immutable response history, snapshot/plan identity checks, index/grants and INCIDENT_DETAILS_UPDATED audit action.
031: original-transaction seals for ritual/measurement evidence; historical transaction facts stay unknown. New provenance cannot be attached after original command commit.

001-026 were not edited. Runtime role has SELECT/INSERT only on new evidence tables; no UPDATE/DELETE/TRUNCATE/TRIGGER. PostgreSQL tests verify grants and ordinary owner-role rewrite denials. These are not superuser-proof guarantees.

## Actual RED/GREEN and validation

All Maven commands used one runner, actual cached Java17 image, Windows PowerShell, timeout1200:

```powershell
powershell.exe -NoProfile -Command 'docker run --rm -v X:\projects\seasonPlan:/workspace -v C:\Users\pochk\.m2:/root/.m2 -v /var/run/docker.sock:/var/run/docker.sock -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" "-Dtest=SELECTION" test'
```

For whole builds, replace test selection and `test` with `clean verify`. Final Java-version enforcer passed. Earlier work results were not relabeled as operational results.

1. PollenExecutionControllerTest RED missing controller. Initial fixture used wrong role name; corrected to existing POLLEN_GUARDIAN and reran expected RED. Initial GREEN with PollenConsumptionDurabilityTest,PollenDurableCommandTest,CapabilityDependencyTest,OwnerQueryBoundaryTest:14 tests.
2. RitualCommandServiceTest RED missing contracts/ports/service; GREEN2. Further finish/diagnostic RED then GREEN3.
3. PostgresExecutionRepositoriesTest#ritualStartReceiptSurvivesCompletionAndCannotBeRewritten integration RED exposed duplicate existing pollen reconciliation mapping; removed new duplicate, retained old route. Further failures exposed revision0 validity and timestamp precision; corrected domain validation/canonical times. Combined PostgreSQL/API/boundary GREEN14 at that checkpoint.
4. RitualControllerTest RED missing controller, then event/finish404. Interrupted original run later completed2 tests/1 expected failure. Recovery added mappings without repeating old RED. PollenUsageHttpTest initially had fixture facade signature error, then actual RED because plan route did not reach owner. Corrected unreleased route to plan identity. Recovery GREEN3 tests.
5. PostgresExecutionRepositoriesTest#ritualProtocolKeepsTrustedActorAfterRestart RED missing actor accessor. Domain/JDBC metadata and028; combined GREEN7.
6. MetricIngestionTest RED missing types/service/ports. Added assessment happy-path assertions before production. Corrected wrong fixture unit to existing CELSIUS. Unit tests GREEN; PostgreSQL RED for missing runtime evidence assembly.
7. PostgresExecutionRepositoriesTest#territoryMeasurementReplayRetainsPinnedAssessmentAndAtomicCriticalEffects RED before029/JDBC/wiring. Corrected fixture missing required territory UUID. Canonical numerical representation ensures restart equality. Combined GREEN4.
8. ResponseCommandsTest,MetricControllerTest RED missing contracts/services/controller; actual owner implementations and fail-closed adapters GREEN3.
9. ResponseControllerTest,PostgresExecutionRepositoriesTest#manualResponseHistoryReplaysAndKeepsOriginalOpeningDetails RED missing HTTP/runtime persistence.030 and wiring; combined GREEN4 including ResponseCommandsTest.
10. RitualLaunchRulesTest RED missing current-revision domain rule. Implemented rule and successful authority callback inside actual owner transaction. Focused GREEN6 with ritual service/HTTP.
11. First whole clean verify:608 tests,3 failures (foreign wildcard import; isolated composition fixture missing new ports; nullable Boolean record components rejected by deep-immutability guard). Fixed explicit allowed imports and production nested immutable classification value. Added only missing mock ports to fixture; no guard/assertion weakening. Focused CapabilityDependencyTest,OwnerQueryServiceTest,PollenServiceCompositionTest,MetricIngestionTest GREEN11.
12. PostgresExecutionRepositoriesTest#ritualReceiptCannotBeAttachedAfterSessionTransaction behavioral RED allowed late receipt.031 seals it. Combined PostgreSQL GREEN3 with original-receipt and measurement persistence tests.
13. Added real-service/transaction replay/protocol/failure and invalid-import rollback tests plus OperationalHttpSecurityTest. Focused GREEN3.
14. Extended immutable-contract guard coverage to new APIs, added runtime privilege assertions and real manual response progression/blocked resolution/DONE/resolution/reopen/conflicting replay checks. RuntimeDatabasePrivilegesTest,ImmutableCommandContractTest,PostgresExecutionRepositoriesTest#manualResponseHistoryReplaysAndKeepsOriginalOpeningDetails GREEN26.
15. MetricControllerTest validation-handler RED missing scoped advice; implemented sanitized400 transport. Its GREEN is in final full run, not claimed as a separate command.
16. **Final whole clean verify GREEN:613 tests, zero failures/errors/skips, packaged JAR,5m44s, finished2026-11-24T20:16:58Z.** Includes entire architecture, PostgreSQL, RBAC/security, original pollen/work and compatibility suites. No disabled/excluded tests or weakened source guards.
17. git diff --check -- backend ARCH.md passed (normal Windows line-ending warnings only). git diff --cached --name-only empty. Tracked001-018 migration diff empty.

## Residual limits and next step

Approved launch/completion, assessment/source/responsibility and manual-response policies are not configured; affected production mutations fail closed. Undefined HIGH-emergency/recovery/cancellation/responsible-account decisions were not invented. Existing educational direct service paths remain for compatibility/tests; new HTTP does not silently choose them as authority.

Sensor polling/checkpoints/live clients, scheduled escalation, owner-defined CORRECTION/recovery transitions, reporting assembly, identity directory and other ARCH14.1 pending items remain later mission work. No real provider capability was verified. Histories load owner facts before returning lists; database-scale pagination/load guarantees remain unproven. No frontend/deployment/FreeBSD or superuser-proof claim.

Recommended next step: independent review of this operational slice, then continue remaining approved roadmap phases. This report does not grant release acceptance.

## Changed operational paths

Shared files already contain inherited work-phase changes; only operational portions are delivered here.

- ARCH.md
- backend/src/main/java/com/seasonplan/audit/api/AuditAction.java
- backend/src/main/java/com/seasonplan/bootstrap/LifecycleConfiguration.java
- backend/src/main/java/com/seasonplan/monitoring/adapter/out/persistence/JdbcClimateMetricRepository.java
- backend/src/main/java/com/seasonplan/monitoring/adapter/out/persistence/JdbcMeasurementEvidenceRepository.java
- backend/src/main/java/com/seasonplan/monitoring/api/MetricIngestion.java
- backend/src/main/java/com/seasonplan/monitoring/api/MetricPolicyUnavailableException.java
- backend/src/main/java/com/seasonplan/monitoring/application/MetricIngestionService.java
- backend/src/main/java/com/seasonplan/monitoring/application/UnavailableMetricAssessmentPolicy.java
- backend/src/main/java/com/seasonplan/monitoring/application/port/MeasurementEvidenceRepository.java
- backend/src/main/java/com/seasonplan/monitoring/application/port/MetricAssessmentPolicy.java
- backend/src/main/java/com/seasonplan/monitoring/domain/ClimateMetric.java
- backend/src/main/java/com/seasonplan/monitoring/domain/MeasurementRules.java
- backend/src/main/java/com/seasonplan/response/adapter/out/persistence/JdbcResponseHistoryRepository.java
- backend/src/main/java/com/seasonplan/response/api/ResponseCommands.java
- backend/src/main/java/com/seasonplan/response/api/ResponsePolicyUnavailableException.java
- backend/src/main/java/com/seasonplan/response/application/IncidentResponseService.java
- backend/src/main/java/com/seasonplan/response/application/ResponseCommandService.java
- backend/src/main/java/com/seasonplan/response/application/UnavailableResponsePolicy.java
- backend/src/main/java/com/seasonplan/response/application/port/ResponseHistoryRepository.java
- backend/src/main/java/com/seasonplan/response/application/port/ResponseOperationPolicy.java
- backend/src/main/java/com/seasonplan/response/domain/ResponseCommandRules.java
- backend/src/main/java/com/seasonplan/ritual/adapter/out/persistence/JdbcRitualSessionRepository.java
- backend/src/main/java/com/seasonplan/ritual/adapter/out/persistence/JdbcRitualStartRepository.java
- backend/src/main/java/com/seasonplan/ritual/api/RitualCommands.java
- backend/src/main/java/com/seasonplan/ritual/api/RitualPolicyUnavailableException.java
- backend/src/main/java/com/seasonplan/ritual/application/RitualCommandService.java
- backend/src/main/java/com/seasonplan/ritual/application/RitualService.java
- backend/src/main/java/com/seasonplan/ritual/application/UnavailableRitualAuthority.java
- backend/src/main/java/com/seasonplan/ritual/application/port/RitualAuthority.java
- backend/src/main/java/com/seasonplan/ritual/application/port/RitualStartRepository.java
- backend/src/main/java/com/seasonplan/ritual/domain/RitualLaunchRules.java
- backend/src/main/java/com/seasonplan/ritual/domain/RitualSession.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleExceptionHandler.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/MetricController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/OperationalRequestExceptionHandler.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/PollenExecutionController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/ResponseController.java
- backend/src/main/java/com/seasonplan/workflows/adapter/in/web/RitualController.java
- backend/src/main/resources/db/changelog/db.changelog-master.yaml
- backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java
- backend/src/test/java/com/seasonplan/lifecycle/config/PollenServiceCompositionTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java
- backend/src/test/java/com/seasonplan/lifecycle/service/PollenUsageHttpTest.java
- backend/src/test/java/com/seasonplan/monitoring/application/MetricControllerTest.java
- backend/src/test/java/com/seasonplan/monitoring/application/MetricIngestionTest.java
- backend/src/test/java/com/seasonplan/response/application/ResponseCommandsTest.java
- backend/src/test/java/com/seasonplan/response/application/ResponseControllerTest.java
- backend/src/test/java/com/seasonplan/ritual/application/OperationalHttpSecurityTest.java
- backend/src/test/java/com/seasonplan/ritual/application/RitualCommandServiceTest.java
- backend/src/test/java/com/seasonplan/ritual/application/RitualControllerTest.java
- backend/src/test/java/com/seasonplan/ritual/application/RitualLaunchRulesTest.java
- backend/src/test/java/com/seasonplan/work/application/PollenExecutionControllerTest.java

## Tests added/updated

- backend/src/test/java/com/seasonplan/architecture/ImmutableCommandContractTest.java
- backend/src/test/java/com/seasonplan/lifecycle/config/PollenServiceCompositionTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java
- backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java
- backend/src/test/java/com/seasonplan/lifecycle/service/PollenUsageHttpTest.java
- backend/src/test/java/com/seasonplan/monitoring/application/MetricControllerTest.java
- backend/src/test/java/com/seasonplan/monitoring/application/MetricIngestionTest.java
- backend/src/test/java/com/seasonplan/response/application/ResponseCommandsTest.java
- backend/src/test/java/com/seasonplan/response/application/ResponseControllerTest.java
- backend/src/test/java/com/seasonplan/ritual/application/OperationalHttpSecurityTest.java
- backend/src/test/java/com/seasonplan/ritual/application/RitualCommandServiceTest.java
- backend/src/test/java/com/seasonplan/ritual/application/RitualControllerTest.java
- backend/src/test/java/com/seasonplan/ritual/application/RitualLaunchRulesTest.java
- backend/src/test/java/com/seasonplan/work/application/PollenExecutionControllerTest.java

No staged files: **true**. Independent review: **required; not yet performed**.
