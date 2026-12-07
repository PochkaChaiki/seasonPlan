# Identity, notification and audit delivery

## Result

Implemented the identity, notification and audit phase. The recovery resumed the already running Java 17 verification and did not edit repository files or start another Maven runner. The exact container `e0259efebe93b63d3b0bb5fe707a0c4116e79bdf65d488a6c78f7be25609464e` (`seasonplan-identity-final`) exited 0. Maven `clean verify` finished at **2026-11-25T10:08:38Z** in **10:08**: **676 tests, zero failures, errors or skips**, and `BUILD SUCCESS` after Boot JAR repackaging. The XML totals match across 128 Surefire suites. This is phase completion evidence, not independent acceptance or a complete UC-1 to UC-5 release verdict.

Migrations 001–040 and the earlier work, operational, reporting, external-data, planning, and resource checkpoints were retained. `work-execution-recovery.md` is the obsolete one-method prototype; `work-participation-delivery.md` describes the retained work implementation. The previous 666-test resource verify and 657-test planning verify are not evidence for newer identity code.

No `.env` read, frontend edits, Visual Paradigm edits, staging, commits, pushes, or user-path changes. `.gitignore`, Obsidian workspace, TestPlan, RiskList, scripts and all `arch_docs/diagrams` paths were preserved. `git diff --cached --name-only` was empty. `git diff --check -- ARCH.md backend` exited 0 (only line-ending warnings). The proposed Tree OpenAPI JSON parsed. `ARCH.md` has one §14.8 and records the actual identity phase interfaces and interactions in §14.11.

## Implemented contracts and runtime

- **Identity owner:** `RecipientDirectory.activeUsersForRole` and `UserReferenceQueries.findActiveUser` provide current active UUIDs and immutable minimal user references via `JdbcIdentityDirectory`. No passwords, security entities or mail addresses are exposed. `IdentityNotificationRecipientDirectory` connects the notification-owned required port to identity public APIs and accepts only known role tokens or canonical account UUIDs. No foreign repository access or capability cycle.
- **Delivery:** The transactional `NotificationOutbox` stores target intents. After commit, `JdbcNotificationDeliveryWorker` resolves current recipients and materializes one durable row per event/user/channel. The first successful resolution snapshots membership; later role changes do not replay an already-resolved intent. Overlapping role/direct intents cannot create duplicate per-user delivery. Empty resolution retries with bounded backoff and expires at 24 hours without any fabricated delivery. Each attempt checks that the user is still active. In-app insert and its result commit together; email has independent retry state. The existing SMTP configuration remains; map actual UUIDs to addresses, not role aliases. SMTP may repeat after an ambiguous result.
- **Producers:** Submit emits an approval notice to `CHIEF_GUARDIAN` in the same transaction as state and audit. A proposed assignment or replacement emits a confirmation notice for its provisioned account, or a follow-up to the assigning coordinator if no account is linked. A confirmed assignment does not emit that notice. The existing durable task and correction deadline jobs retain owner policy gates and system provenance; their role intents now reach real inboxes. Existing review, incident and metric intents are retained.
- **Pollen:** Only authorized typed insufficient-capacity evidence creates a deficit alert. The proposed Tree HTTP denial has exact version/code and bounded JSON; generic rejections or unknown outcomes are not deficit evidence. A provider denial is durable before local audit/outbox application so same-key replay repairs that step without redispatch. Actual runtime binds the JDBC outbox to the existing consumption qualifier; isolated composition without the consumption outbox still fails before spending. Current-material funding, cross-kind uncertainty, actor/key identity and remote dispatch phases are unchanged. The Tree remains resource authority.
- **Inbox:** `NotificationInboxQueries` provides the owner query. `GET /notifications` retains its newest-first array, bounded to 50 and selected by the authenticated session user alone. Caller-supplied recipient or actor fields cannot change the selection.
- **Audit:** `AuditQueries` provides an immutable page, with `createdAt DESC, id DESC`, exact actor/action/season/object filters and an inclusive/exclusive ISO date range. `GET /audit-log` is read-only for active, authenticated users per Vision §5.9. The existing Chief/owner season-review route and its JSON are unchanged. Owners store explicit object references when they have them; season remains the object anchor where it is the recorded subject. No web mutation API.

## Forward schema

- `041-notification-user-delivery.sql` preserves legacy rows, carries forward exact UUID state and unresolved pending logical intents, and does not re-send terminal role deliveries. New per-user rows reference actual users. The inbox insert guard requires an active UUID and exact event evidence. Runtime can update only queue progress fields and cannot rewrite the outbox/inbox contents.
- `042-audit-search.sql` adds the deficit action, date/actor/object indexes and a PostgreSQL-generated `sha256-v1` seal over the stored row for new entries. Old rows are not rewritten or assigned retroactive seals. Existing runtime update/delete/truncate protections continue to apply.

## Actual RED, GREEN and integration evidence

All runs used one Docker Maven runner with the actual `seasonplan-backend:latest` Java 17 image; the Spring integration logs report Temurin 17.0.17. The Windows and Docker bindings are as follows. Focused runs substituted `"-Dtest=SELECTION" test` for `clean verify`. The final command was detached so a wrapper timeout could not be mistaken for the test result.

```text
powershell.exe -NoProfile -Command 'docker run -d --name seasonplan-identity-final --mount "type=bind,source=X:\projects\seasonPlan,target=/workspace" --mount "type=bind,source=C:\Users\pochk\.m2,target=/root/.m2" --mount "type=bind,source=/var/run/docker.sock,target=/var/run/docker.sock" -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e DOCKER_API_VERSION=1.44 -w /workspace/backend seasonplan-backend:latest mvn -B "-Dapi.version=1.44" clean verify'
```

1. **Behavioral RED:** `PostgresLifecyclePersistenceTest#submittedPlanResolvesChiefRoleToActiveInboxUsers+auditHttpUsesActiveSessionAndFiltersWithStablePages`: 2 tests, 2 expected failures (empty active Chief inbox and audit route 404). The original runner was inspected after the wrapper timed out; the failures came from that runner, not from the timeout.
2. **Behavioral RED:** `PostgresLifecyclePersistenceTest#insufficientCapacityNotifiesPlannerOnceAcrossProviderDenialReplay+proposedAssignmentNotifiesLinkedParticipantWithoutTreatingLabelAsAccount`: 2 tests, 2 expected missing-notice failures. Finished at 09:35:42Z.
3. **Focused integration:** `PostgresLifecyclePersistenceTest,PostgresExecutionRepositoriesTest,ExternalDataJobsPostgresTest,RuntimeDatabasePrivilegesTest,AuditAppendIdempotencyTest,NotificationControllerSecurityTest,CapabilityDependencyTest,OwnerQueryBoundaryTest,ImmutableCommandContractTest,SeasonPlanServiceTest,MagicTaskServiceTest`: 147 tests, 3 failures, zero errors/skips. Source guards and PostgreSQL migrations passed. Bound the real JDBC outbox to the existing qualifier; changed the rollback injection to the existing Spring data access exception type so identity comparison tests the rollback path; removed the accidental test-clock timestamp filter on an audit service that uses its runtime clock. Business assertions were not disabled.
4. **First full integration:** `clean verify` ran 676 tests with one failure, zero errors/skips, at 09:58:12Z. Only `PollenServiceCompositionTest` failed: the programmatically registered mock acquired the new production bean name. Registered that isolated test's review mock under its explicit non-consumption name. No change to the assertion that missing consumption delivery must prevent spending or to the provider balance assertion.
5. **Final full GREEN:** original detached `clean verify` at 10:08:38Z: **676/0/0/0**, exit 0 and repackaged JAR. No new verification run or source edit in recovery. `docker logs seasonplan-identity-final` retains the full build log. `docker inspect` confirms completion and no Maven or PostgreSQL test containers remain active.

```text
[INFO] Tests run: 676, Failures: 0, Errors: 0, Skipped: 0
[INFO] Replacing main artifact /workspace/backend/target/seasonplan-backend-0.1.0-SNAPSHOT.jar with repackaged archive, adding nested dependencies in BOOT-INF/.
[INFO] BUILD SUCCESS
[INFO] Total time:  10:08 min
[INFO] Finished at: 2026-11-25T10:08:38Z
```

Independent checks: `backend/target/surefire-reports/TEST-*.xml` totals 128 suites and 676/0/0/0. Notable green suites include `PostgresLifecyclePersistenceTest` (40), `RuntimeDatabasePrivilegesTest` (25), `ExternalDataJobsPostgresTest` (2), `NotificationControllerSecurityTest` (2), `PollenServiceCompositionTest` (2), `RestPollenTreeClientTest` (87) and `SmtpNotificationEmailGatewayTest` (3). These counts are part of the 676 total. The actual PostgreSQL 14 tests prove active multi-user inbox visibility and HTTP isolation, role/UUID resolution and overlap deduplication, retry/expiry for no recipient, independent failed email, transactional producer rollback, replay, configured pollen delivery, system job actor/object provenance, immutable audit sealing and restricted grants. Architecture tests prove the DAG and owner boundaries remain intact.

`backend/target/seasonplan-backend-0.1.0-SNAPSHOT.jar`: 67,591,664 bytes; SHA-256 `79b5d34cdf68961065c20213e346db87624b58372bceac1232d213acf51ab6e7`. Manifest: `Build-Jdk-Spec: 17`, Spring Boot `JarLauncher`, `Start-Class: com.seasonplan.SeasonPlanApplication`.

## Review limits and next step

Independent acceptance review remains required. Scope excludes general plan/dashboard pagination, new UI, load proof, deployment, backup/restore and FreeBSD proof. Actual Tree behavior is not verified by contract stubs. The existing production policy gates still require approved adapters; this phase does not invent timing, formula, recovery or emergency rules. Configure SMTP and actual recipient UUID address mappings where email is required. Delivery is not exactly once over SMTP; audit hashes do not replace independently protected copies and do not constrain privileged administrators. Offset pages are not a frozen snapshot across concurrent writes.

## Changed repository paths for this phase

- `ARCH.md`
- `backend/src/main/java/com/seasonplan/audit/adapter/out/persistence/JdbcAuditLogRepository.java`
- `backend/src/main/java/com/seasonplan/audit/api/AuditAction.java`
- `backend/src/main/java/com/seasonplan/audit/api/AuditLogEntry.java`
- `backend/src/main/java/com/seasonplan/audit/api/AuditQueries.java`
- `backend/src/main/java/com/seasonplan/audit/api/AuditTrail.java`
- `backend/src/main/java/com/seasonplan/audit/application/AuditLogService.java`
- `backend/src/main/java/com/seasonplan/audit/domain/AuditReplayIdentity.java`
- `backend/src/main/java/com/seasonplan/bootstrap/LifecycleConfiguration.java`
- `backend/src/main/java/com/seasonplan/bootstrap/NotificationDeliveryConfiguration.java`
- `backend/src/main/java/com/seasonplan/identity/adapter/out/persistence/JdbcIdentityDirectory.java`
- `backend/src/main/java/com/seasonplan/identity/api/RecipientDirectory.java`
- `backend/src/main/java/com/seasonplan/identity/api/UserReferenceQueries.java`
- `backend/src/main/java/com/seasonplan/monitoring/application/MetricImportService.java`
- `backend/src/main/java/com/seasonplan/monitoring/application/MetricIngestionService.java`
- `backend/src/main/java/com/seasonplan/monitoring/application/MonitoringService.java`
- `backend/src/main/java/com/seasonplan/notification/adapter/in/web/NotificationController.java`
- `backend/src/main/java/com/seasonplan/notification/adapter/out/mail/ConfiguredNotificationRecipientResolver.java`
- `backend/src/main/java/com/seasonplan/notification/adapter/out/mail/SmtpNotificationEmailGateway.java`
- `backend/src/main/java/com/seasonplan/notification/adapter/out/persistence/JdbcNotificationDeliveryGateway.java`
- `backend/src/main/java/com/seasonplan/notification/adapter/out/persistence/JdbcNotificationDeliveryWorker.java`
- `backend/src/main/java/com/seasonplan/notification/adapter/out/persistence/JdbcNotificationOutbox.java`
- `backend/src/main/java/com/seasonplan/notification/api/NotificationDeliveryGateway.java`
- `backend/src/main/java/com/seasonplan/notification/api/NotificationInboxQueries.java`
- `backend/src/main/java/com/seasonplan/notification/api/NotificationRecipientDirectory.java`
- `backend/src/main/java/com/seasonplan/notification/application/NotificationInboxService.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/fake/FakePollenTreeClient.java`
- `backend/src/main/java/com/seasonplan/pollen/adapter/out/http/RestPollenTreeClient.java`
- `backend/src/main/java/com/seasonplan/pollen/application/PollenService.java`
- `backend/src/main/java/com/seasonplan/pollen/application/port/PollenProviderRejectedException.java`
- `backend/src/main/java/com/seasonplan/reporting/application/SeasonReportingService.java`
- `backend/src/main/java/com/seasonplan/reporting/application/SeasonReportService.java`
- `backend/src/main/java/com/seasonplan/response/application/CorrectionEscalationService.java`
- `backend/src/main/java/com/seasonplan/response/application/IncidentResponseService.java`
- `backend/src/main/java/com/seasonplan/response/application/MetricReactionService.java`
- `backend/src/main/java/com/seasonplan/ritual/application/RitualService.java`
- `backend/src/main/java/com/seasonplan/season/application/SeasonPlanService.java`
- `backend/src/main/java/com/seasonplan/work/adapter/out/persistence/JdbcParticipantAccountLink.java`
- `backend/src/main/java/com/seasonplan/work/application/AssignmentConfirmationNotices.java`
- `backend/src/main/java/com/seasonplan/work/application/AssignmentParticipationService.java`
- `backend/src/main/java/com/seasonplan/work/application/AssignmentReplanningService.java`
- `backend/src/main/java/com/seasonplan/work/application/MagicTaskService.java`
- `backend/src/main/java/com/seasonplan/work/application/ParticipantProvisionService.java`
- `backend/src/main/java/com/seasonplan/work/application/port/ParticipantAccountLink.java`
- `backend/src/main/java/com/seasonplan/work/application/TaskDeadlineService.java`
- `backend/src/main/java/com/seasonplan/work/application/WorkExecutionService.java`
- `backend/src/main/java/com/seasonplan/workflows/adapter/in/web/AuditQueryController.java`
- `backend/src/main/java/com/seasonplan/workflows/application/IdentityNotificationRecipientDirectory.java`
- `backend/src/main/resources/db/changelog/changes/041-notification-user-delivery.sql`
- `backend/src/main/resources/db/changelog/changes/042-audit-search.sql`
- `backend/src/main/resources/db/changelog/db.changelog-master.yaml`
- `backend/src/main/resources/openapi/pollen-tree-v1-proposed.json`
- `backend/src/test/java/com/seasonplan/lifecycle/api/NotificationControllerSecurityTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/config/PollenServiceCompositionTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/http/RestPollenTreeClientTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/AuditAppendIdempotencyTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/ExternalDataJobsPostgresTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresExecutionRepositoriesTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/PostgresLifecyclePersistenceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/infrastructure/jdbc/RuntimeDatabasePrivilegesTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/MagicTaskServiceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonPlanServiceTest.java`
- `backend/src/test/java/com/seasonplan/lifecycle/service/SeasonPlanTestFixture.java`
