# System architecture and module contracts

## 1. Scope and source documents

The architecture requirements are derived from:

- [Use Case Specification](arch_docs/USE_CASE_SPECIFICATION.md), UC-1–UC-5.
- [System Requirements Specification](arch_docs/SYSTEM_REQUIREMENTS_SPECIFICATION.md), called **SRS** below.
- [Vision](arch_docs/VISION.md).

Sections 2–13 retain the normative architecture, requirements and implementation approach. Section 14 records the inspected implementation and its public module boundaries. A target, proposed provider contract or open decision is not a claim of completed functionality.

The current implementation is a capability-based modular monolith. Section 14 describes as-built UC-1–UC-5 backend behavior, including gates and limits. Undefined business rules must be explicit owner-defined policy ports and fail closed until an approved policy is configured. External client contracts may be proposed and tested against local stub servers, but that does not establish real provider support. Existing Visual Paradigm deliverables are outside this implementation task and must not be regenerated or overwritten.

## 2. Architecture decision: modular monolith

Use a **client–server web application with a modular-monolith backend**.

- **Frontend:** React 18, JavaScript, HTML and CSS. Russian is the primary interface language.
- **Backend:** Java 17, Spring Boot 3.2 / Spring Framework 6, built with Maven.
- **Database:** one PostgreSQL 14 database.
- **Public API:** REST, JSON UTF-8, described with OpenAPI 3.0.
- **Deployment:** one backend application artifact. Initially, one application instance.
- **Module communication:** Java interfaces and method calls inside the same process, not internal HTTP APIs.
- **Background work:** scheduled jobs inside the same application, with durable work records in PostgreSQL.

**This is not a microservice architecture.** Modules do not have independent deployments, databases or network services.

The application can serve the built React files as static resources. Frontend source and backend source remain separate. The frontend accesses business data only through backend APIs. Node.js is required for frontend builds, not for production request handling.

### Why this fits

The main difficulty is business consistency, not independent service scaling:

- Approval depends on a confirmed pollen reservation.
- Readiness depends on tasks, assignments, resources and blockers.
- A critical incident must affect the season state immediately.
- Completion depends on work, incidents, ritual results and report data.
- Critical changes and their audit records must commit together.

One database permits local transactions for these rules. A modular monolith also limits deployment work on Helios. The stated load does not, by itself, justify distributed services.

Do not initially add a message broker, distributed cache, separate workflow engine, separate reporting service or time-series database. Do not use event sourcing. These are not needed to satisfy the described use cases.

## 3. System view

```text
Browser: React application
        |
        | HTTPS / REST / JSON
        v
+-------------------------------------------------------------+
| One Spring Boot application                                 |
|                                                             |
| Authentication / RBAC / REST endpoints                      |
|                      |                                      |
| Use-case workflows: planning -> preparation -> operation     |
|                      -> completion                          |
|                      |                                      |
| Season | Pollen | Work | Ritual | Monitoring | Response      |
| Reports | Reference data | Audit | Notifications             |
|                                                             |
| Persistence adapters | External adapters | Background jobs   |
+---------------+-------------------------+---------------------+
                |                         |
                | JDBC                    | HTTPS / WSS
                v                         v
          PostgreSQL 14          Pollen Tree API
                                 Natural Calendar API
                                 Climate metric sources
```

TLS terminates at a Helios-provided ingress, if available, or at the application HTTPS endpoint. The database is not accessible from browsers. External integration calls use API keys or mTLS.

WebSocket is optional. REST polling is sufficient for the initial user interface and the specified 1–5 minute metric refresh. A metric-source adapter can use WSS when the source requires it.

## 4. Backend modules and ownership

Organize the backend **by business capability first**, with layers inside each module.

| Module         | Owns                                                             | Main responsibilities                                                                                 |
| -------------- | ---------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| `season`       | Plans, revisions, decisions and season status                    | Parameter validation, revision history, permitted transitions, strategic parameter locking            |
| `pollen`       | Reservation records, demand calculation and consumption receipts | Coordinate the Pollen Tree API, confirm resources, compare actual usage with the reserve              |
| `work`         | Tasks, assignments and minimal participant records               | Required categories and roles, talent compatibility, participation confirmation, scheduling conflicts |
| `ritual`       | Ritual sessions, participant snapshots and ritual events         | Durable execution record, launch evidence, outcomes and failure reasons                               |
| `monitoring`   | Metric observations and calculated deviations                    | Manual entry, import, source ingestion, history and threshold evaluation                              |
| `response`     | Incidents and corrective actions                                 | Classification, ownership, deadlines, escalation and stabilization evidence                           |
| `reporting`    | Report versions and approval records                             | Aggregate season results, KPI, comparison, HTML/PDF export and archive access                         |
| `reference`    | Territory references and calendar-rule snapshots                 | Obtain external rules and expose the version used for validation                                      |
| `identity`     | Accounts, access roles and account-role links                    | Authentication and RBAC; no full fairy biography                                                      |
| `audit`        | Append-only audit entries                                        | Record critical changes and expose authorized read-only queries                                       |
| `notification` | Recipient notifications and delivery state                       | Approval requests, resource warnings, assignment reminders, deadlines and incident alerts             |
| `workflows`    | Cross-module use-case coordination                               | Execute UC-1–UC-5 and automatic reactions without moving business ownership between modules           |

`workflows` is a composition layer, not a generic workflow engine. For example, it checks readiness through module interfaces and then asks `season` to apply a permitted transition.

### Dependency rules

1. A module owns its tables and repositories. Other modules must not write those tables directly.
2. Modules expose small Java contracts in `api`. These are not REST endpoints.
3. Cross-module workflows depend on these public contracts, not on repository implementations.
4. Business modules must not depend back on `workflows`. Avoid circular dependencies.
5. Within a module, adapters depend on application interfaces; application logic depends on the domain and declared ports.
6. Domain classes do not depend on Spring, JDBC, HTTP clients or fake integrations.
7. A small `shared` package may contain identifiers, time abstractions and basic value types. It must not become a shared business model.
8. Read-only dashboard and report queries may join module-owned data through explicit query adapters. They must not bypass write-side rules.

For this application, Spring JDBC with explicit repository adapters is a suitable persistence choice. Use versioned database migrations, for example Liquibase, which is named in the SRS. Keep SQL and persistence mapping out of the domain.

## 5. Proposed domain model

### 5.1 Main entities

An aggregate is a consistency boundary, not a container for every object connected to a season. Store references between aggregates by identifier. Do not load all metrics, tasks and incidents to modify a `SeasonPlan`.

| Entity                   | Owner        | Important data and purpose                                                                                                                                                                                                |
| ------------------------ | ------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **SeasonPlan**           | `season`     | ID, season type, period, launch window, completion window, territory references, phenomenon parameters, metric targets, planner, status, business revision and concurrency version. Central business record.              |
| **SeasonPlanRevision**   | `season`     | Plan ID, revision number, parameter snapshot, author, time and reason. Preserves the parameters used for a decision, calculation or report.                                                                               |
| **SeasonDecision**       | `season`     | Plan revision, decision type, decision maker, time, outcome, comments and conditions. Records approval, return for changes, launch authorization and completion decisions where required.                                 |
| **Territory**            | `reference`  | Stable ID, external calendar reference, name and time-zone reference. No geographical or physical simulation.                                                                                                             |
| **CalendarRuleSnapshot** | `reference`  | External rule version, validity interval, fetch time, scope and rule data. Records which external rules were used; does not replace the calendar as authority.                                                            |
| **PollenReservation**    | `pollen`     | Season ID, plan revision, calculated demand, requested and confirmed amounts, unit, business status, external reservation ID, confirming user and rejection reason. Local record of the external resource agreement.      |
| **PollenConsumption**    | `pollen`     | Reservation ID, quantity, occurrence time, actor, external receipt and operation reference. Records consumption accepted by the Pollen Tree API.                                                                          |
| **MagicTask**            | `work`       | Season ID, category, required talent, planned execution interval, deadline, mandatory flag, status and result. Aggregate root for task assignments.                                                                       |
| **FairyAssignment**      | `work`       | Task ID, participant ID, task role, assigned interval, confirmation status and confirmation time. Child entity of `MagicTask`.                                                                                            |
| **FairyParticipant**     | `work`       | ID, display name, talent references, relevant availability and optional user-account ID. Minimal operational participant, not a detailed character profile.                                                               |
| **RitualSession**        | `ritual`     | Season ID, approved plan revision, planned and actual times, launch outcome, completion outcome, failure reason and readiness-check reference. Separate aggregate because a ritual can last 24–72 hours.                  |
| **RitualParticipant**    | `ritual`     | Session ID, participant ID, role and confirmation evidence captured at launch. Historical snapshot, not a live link to a mutable assignment list.                                                                         |
| **RitualEvent**          | `ritual`     | Session ID, time, event type, actor/source and event details. Append-only ritual protocol.                                                                                                                                |
| **ClimateMetric**        | `monitoring` | Season and territory IDs, observation and receipt times, temperature, humidity, migration index, source and source record ID. May carry a persisted deviation assessment and its policy/target versions.                  |
| **MagicIncident**        | `response`   | Season ID, type, severity, status, detection time, cause, consequences, responsible user and resolution evidence. Separate aggregate.                                                                                     |
| **CorrectionAction**     | `response`   | Season ID, optional incident reference, originating metric/trigger reference, responsible person, deadline, status, result and escalation history. Can exist without an incident when a deviation requires correction.    |
| **SeasonReport**         | `reporting`  | Season ID, report version, source-data revision or cutoff, presentation parameters, KPI, resource totals, ritual results, deviations, incidents, approval state and approval details. Each approved version is immutable. |

The documents explicitly name reservation states `DRAFT` and `APPROVED`; they also require rejection. An integration call that is still pending must not be presented as an approved reservation.

Except for the specified season states and named reservation states, detailed entity status sets remain a design decision. Do not copy the season state machine into every entity.

### 5.2 Value objects and policies

Use value objects for data without an independent lifecycle:

- `TimeWindow`: start and end, with a documented boundary convention.
- `PollenQuantity`: non-negative decimal quantity and unit; use grams consistently at the application boundary.
- `MetricTarget`: metric kind, target/range, territory scope and relevant period.
- `DeviationAssessment`: score, classification, target revision and calculation-policy version.
- `ReadinessResult`: passed checks, failed checks, reasons and the versions checked.
- `ApprovalCondition`: a condition that must be satisfied before launch.

Use explicit domain policies for calendar compliance, pollen demand, deviation calculation, mandatory task categories, mandatory roles and permitted operations in an emergency.

**Do not invent formulas or thresholds.** The three documents do not define the pollen calculation, `deviation_score`, KPI formulas or the complete seasonal rule set. Keep these policies replaceable and versioned. A deterministic educational policy must be identified as a temporary implementation, not as an established business rule.

### 5.3 Supporting records

These records support the application but are not additional fairy-world concepts:

| Record | Purpose |
|---|---|
| `UserAccount`, `AccessRole`, `UserRole` | Authentication and access permissions |
| `ReadinessCheck` | Saved evidence of a readiness evaluation, including plan and dependency versions |
| `AuditEntry` | Immutable time, actor, action, object, relevant change details, correlation ID and payload hash |
| `Notification` | Recipient, cause, message, creation time, read state and delivery state |
| `OutboxMessage` | Durable request for notification delivery or another retryable background operation |
| `IntegrationOperation` | External operation key, request reference, result, attempts and reconciliation state |

Keep **access role**, **task role** and **talent** separate. A water talent is not an authorization role. An assigned participant need not have a login unless direct confirmation or other user actions are required.

### 5.4 Main relationships

```text
SeasonPlan 1 ---- * SeasonPlanRevision
SeasonPlan 1 ---- * SeasonDecision
SeasonPlan * ---- * Territory
SeasonPlan 1 ---- * PollenReservation       [historical revisions]
PollenReservation 1 ---- * PollenConsumption
SeasonPlan 1 ---- * MagicTask
MagicTask 1 ---- * FairyAssignment * ---- 1 FairyParticipant
SeasonPlan 1 ---- * RitualSession           [attempts/history]
RitualSession 1 ---- * RitualParticipant
RitualSession 1 ---- * RitualEvent
SeasonPlan 1 ---- * ClimateMetric * ---- 1 Territory
SeasonPlan 1 ---- * MagicIncident
SeasonPlan 1 ---- * CorrectionAction
MagicIncident 0..1 ---- * CorrectionAction
SeasonPlan 1 ---- * SeasonReport            [versions]
```

Allow at most one effective reservation for the relevant plan revision and at most one running launch ritual per season. Historical reservations and failed ritual attempts remain available.

## 6. Season lifecycle and business controls

Keep the fixed SRS state set:

```text
DRAFT, SUBMITTED, VERIFIED, APPROVED, RITUAL_READY,
ACTIVE, CORRECTION, EMERGENCY, COMPLETED, ARCHIVED, CANCELLED
```

The following is a **proposed transition policy**, not a claim that the documents define every transition:

| Transition or action | Required control |
|---|---|
| `DRAFT -> SUBMITTED` | Required fields, valid intervals, calendar compliance and no forbidden window conflict |
| `SUBMITTED -> VERIFIED` | Record successful verification, if verification is a separate persisted step |
| `SUBMITTED / VERIFIED -> APPROVED` | Chief Keeper decision and confirmed pollen reservation for the current plan revision; UC-2 starts from `SUBMITTED` |
| `SUBMITTED / VERIFIED -> DRAFT` | Return for changes with a reason; preserve decision history |
| `APPROVED -> RITUAL_READY` | Required tasks and roles exist, required assignments are confirmed, resource conditions and additional approval conditions are met |
| Start a ritual | Recheck current readiness and launch authorization; do not trust a saved green checklist |
| `RITUAL_READY -> ACTIVE` | Explicit evidence of ritual success under the agreed success definition |
| `ACTIVE -> CORRECTION` | A deviation requires corrective work under the agreed threshold policy |
| Operational state `-> EMERGENCY` | A qualifying critical incident is registered; notify responsible users |
| `CORRECTION -> ACTIVE` | Required stabilization checks pass |
| `EMERGENCY -> ACTIVE / CORRECTION` | Authorized recovery decision, no unresolved critical blockers, and stabilization checks pass |
| `ACTIVE / CORRECTION -> COMPLETED` | Ritual and mandatory work are complete, critical incidents are closed, report draft exists and the Chief Keeper confirms results |
| `COMPLETED -> ARCHIVED` | Required report version is approved and durably saved |
| `... -> CANCELLED` | Only from states and under conditions explicitly agreed with the business |

There must be no general-purpose endpoint that sets an arbitrary status. Expose business commands such as submit, approve, mark ready, start ritual, confirm completion and archive.

Additional controls:

- Every accepted state transition and critical decision creates an audit entry in the same database transaction.
- Material edits after approval must not silently retain approval for changed parameters. Use revision-bound approval and an explicit return/reapproval process.
- Reservation changes must trigger resource and readiness revalidation. An old confirmation cannot authorize an increased volume.
- Launch checks must use current task, assignment, blocker and resource data.
- In `EMERGENCY`, block the agreed set of dangerous operations, but allow incident handling, diagnostics and approved mitigation.
- Closing one incident does not restore the season if another critical incident remains open.
- Treat operational data in completed/archived seasons as frozen. Report presentation changes create new report versions; they do not rewrite approved results.

**Open decisions:** the exact purpose of `VERIFIED`, return-to-preparation transitions, cancellation rules, conditional approval rules and the recovery authorization matrix are not fully specified.

## 7. Transactions, concurrency and background work

### 7.1 Local consistency

Use one local PostgreSQL transaction for each business command and its audit entries.

For commands that affect season readiness, status, incidents or closure, acquire the season row lock before checking dependent data. All such mutation paths must follow this rule, including background paths. This prevents a task or reservation from changing between a readiness check and a launch decision.

Use a concurrency version to reject stale browser edits. Scheduling checks also need serialization for the affected participant/time scope so two seasons cannot assign the same participant concurrently without detecting a conflict. Use a consistent lock order.

Metric ingestion need not lock the season for every observation. However, a qualifying metric-triggered incident, resulting season transition and audit record must be committed together. Recheck the current season state before applying the reaction.

Use foreign keys, non-null checks, unique constraints and quantity checks as a second protection layer. Cross-row window conflicts require transactional serialization or a suitable PostgreSQL exclusion constraint; a pre-save query alone is not safe.

**Open decision:** the documents do not define whether window conflicts are global or limited to shared territories, or whether touching interval boundaries count as overlap. Do not encode an assumed scope as a final rule.

### 7.2 External pollen operations

The **Pollen Tree API is the resource authority**. Vision requires all pollen operations to pass through that API. The local database stores requests, external confirmations and receipts; it must not maintain an independently authoritative stock balance.

A PostgreSQL transaction cannot atomically commit a remote REST call. Use a durable integration-operation record:

1. Save the requested operation and stable operation key locally.
2. Call the external API without holding a long database transaction or season lock.
3. Record the confirmed result in a short transaction. Recheck the plan revision before applying it.
4. On timeout, record an unknown/pending outcome. Reconcile before retrying a non-idempotent operation.
5. If a result belongs to an obsolete plan revision, do not mark the current plan funded. Reconcile or release the obsolete external reservation through the API.

Use external idempotency keys and status queries where supported. Their availability is an **open integration-contract decision**. Never assume exactly-once remote execution.

If resource confirmation is missing, stale under the agreed freshness policy, or unresolved, block approval/launch. Do not mark an operation successful merely to keep the workflow moving.

### 7.3 Rituals and scheduled work

A ritual lasting 24–72 hours must not hold an HTTP request or database transaction open.

- A start command validates readiness and saves a durable session.
- Later commands/events record progress, successful launch evidence, completion or failure.
- A retry of the same start command returns the same operation/session result.
- Restarting the application must not lose session progress.

Use database-backed scheduled work for metric imports, notifications, deadline warnings, correction escalation, integration reconciliation and report jobs. Save outbox records in the transaction that creates the work. Workers claim records and retry with bounded backoff. Consumers must handle duplicate delivery safely.

Outbox delivery is for retryable side effects. It must not delay a mandatory emergency transition or the audit record for an accepted command.

## 8. Reporting and audit

### Reporting

Build reports from a consistent source snapshot and record its cutoff/revisions. For an expensive export, save the snapshot first and render outside the critical transaction. Before approval or completion, verify that relevant inputs have not changed.

Suggested completion sequence, consistent with SRS FR-71–FR-77:

1. Check completion conditions and generate a report draft.
2. The planner reviews the draft.
3. The Chief Keeper confirms season results; the season becomes `COMPLETED`.
4. Approve and save the report version, then archive the season.

Whether result confirmation and report approval are one decision or two is an **open decision**. Preserve both meanings in the model. Never archive an unapproved report. Never regenerate an approved report in place.

### Audit protection

- Use a dedicated audit table/schema and an application role that can insert and read, but cannot update, delete or truncate audit data.
- Keep schema ownership and migration privileges separate from application credentials.
- Add database-level rejection of prohibited audit mutations. The application role must not be able to disable that protection.
- Save audit data synchronously with business changes. If the audit insert fails, roll back the command.
- Include system actors for scheduled actions, not a fabricated human user.
- Store the canonical payload and its hash for integrity checks. A hash alone is not protection from a privileged attacker who can rewrite both.

**Limit:** PostgreSQL superusers or operating-system administrators can bypass ordinary database protections. Vision's absolute ban on administrator modification cannot be guaranteed by one mutable database alone. Independently protected copies and integrity evidence are needed for stronger assurance; the required threat model must be agreed.

Four-hour backups also do not guarantee zero audit loss after total storage failure. Use durable commits, backups at least every four hours, WAL protection and restore tests. A strict zero-loss requirement for acknowledged writes across a storage disaster requires synchronous protected replication or equivalent infrastructure. Do not claim that a single instance plus periodic backups provides this guarantee.

## 9. API and interface design

The proposed versioned REST naming below is a design outline, not a route migration. The installed Spring paths and their compatibility rules are in §14. The existing development proxy strips the browser's `/api` prefix.

```text
GET/POST   /api/v1/seasons
GET/PATCH  /api/v1/seasons/{id}
POST       /api/v1/seasons/{id}/submit
POST       /api/v1/seasons/{id}/approve
GET        /api/v1/seasons/{id}/readiness
POST       /api/v1/seasons/{id}/mark-ready
POST       /api/v1/seasons/{id}/ritual-sessions
POST       /api/v1/seasons/{id}/confirm-completion
POST       /api/v1/seasons/{id}/archive

/api/v1/seasons/{id}/pollen-reservations
/api/v1/seasons/{id}/tasks
/api/v1/tasks/{id}/assignments
/api/v1/assignments/{id}/confirm
/api/v1/seasons/{id}/metrics
/api/v1/seasons/{id}/incidents
/api/v1/seasons/{id}/correction-actions
/api/v1/seasons/{id}/reports
/api/v1/audit
/api/v1/notifications
```

This is an API outline, not a complete endpoint contract.

- Paginate lists and histories. Filter seasons by status, territory and user, as required by SRS FR-82–FR-85.
- Return stable error codes, understandable Russian messages and failed readiness checks.
- Return a concurrency conflict for a stale edit; do not overwrite newer work.
- Apply idempotency controls to retry-prone creation and external-operation commands.
- Return a durable operation reference for genuinely long-running work.
- The dashboard may use one read-only summary endpoint rather than many browser requests.
- Client-side validation improves usability. The backend remains authoritative.

For the initial same-origin application, Spring Security with server-side sessions is a suitable authentication choice. Use secure, HttpOnly cookies, CSRF protection and backend authorization on every command and protected query. Hiding a button is not authorization. Keep secrets outside source control and audit payloads.

## 10. Proposed project structure

The following tree is designed from the requirements only. It does not describe or require reuse of the current project layout.

```text
/
├── ARCH.md
├── backend/
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/<base-package>/
│       │   │   ├── Application.java
│       │   │   ├── bootstrap/          # Configuration and adapter wiring
│       │   │   ├── workflows/          # UC orchestration and cross-module commands
│       │   │   ├── season/
│       │   │   ├── pollen/
│       │   │   ├── work/
│       │   │   ├── ritual/
│       │   │   ├── monitoring/
│       │   │   ├── response/
│       │   │   ├── reporting/
│       │   │   ├── reference/
│       │   │   ├── identity/
│       │   │   ├── audit/
│       │   │   ├── notification/
│       │   │   └── shared/             # Small technical/value-type foundation
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/changelog/        # Versioned database migrations
│       └── test/
│           ├── java/<base-package>/    # Unit, workflow and integration tests
│           └── resources/             # Test inputs and deterministic fixtures
├── frontend/
│   ├── package.json
│   └── src/
│       ├── app/                       # Routes, session and application shell
│       ├── pages/                     # Dashboard, season, tasks, incidents, etc.
│       ├── features/
│       │   ├── season-planning/
│       │   ├── season-approval/
│       │   ├── season-preparation/
│       │   ├── ritual-control/
│       │   ├── climate-monitoring/
│       │   ├── incident-response/
│       │   └── season-completion/
│       └── shared/
│           ├── api/                   # REST client and transport errors
│           ├── ui/                    # Reusable presentation components
│           └── i18n/                  # Russian interface messages
├── deployment/
│   ├── helios/                        # Native Java deployment and recovery notes
│   └── docker/                        # Container build and local/CI environment
└── .github/workflows/                 # Java 17 build, tests and frontend checks
```

Typical business-module structure:

```text
season/
├── api/                    # Public Java contracts and contract DTOs
├── domain/                 # Aggregates, value objects and business policies
├── application/            # Module use cases; implements public contracts
│   └── port/               # Required repositories and external capabilities
└── adapter/
    ├── in/web/             # Module-local REST endpoints, where appropriate
    └── out/
        ├── persistence/    # JDBC repositories and row mapping
        └── external/       # Only where this module needs external adapters
```

Cross-module endpoints belong to `workflows` and call the relevant module APIs. Do not create empty layers or adapters where they have no use. Start with **one Maven backend module**, not one Maven artifact per business module.

Frontend features mirror user activities, not database tables. They must not implement independent approval, resource-allocation or status-transition rules.

## 11. Deployment and operation

### Helios production target

Deploy the application JAR under OpenJDK 17 on FreeBSD 14.4-STABLE amd64. Serve the compiled frontend from the same application unless available hosting requires a separate static origin. Use PostgreSQL 14 and an HTTPS endpoint.

The documents require both FreeBSD deployment and Docker support. **Do not assume Linux Docker containers can run natively on the specified FreeBSD host.** Provide Docker packaging for a compatible local/CI environment; use native Java deployment on Helios unless an approved compatible container host is available. Actual account permissions, TLS provisioning, database placement and backup destinations remain infrastructure decisions.

Build and test with Java 17, not merely a newer local JDK with source compatibility flags. Keep production settings and credentials external to the JAR.

### Performance and growth

- Index season status, territory membership and responsible-user searches.
- Index metrics by season, territory and observation time.
- Index open incidents, unfinished tasks and correction deadlines.
- Use bounded imports, batch inserts and paginated histories.
- Test the three-second main-screen target and five-second standard-operation/save target.
- Treat 1,000 metrics per season as a minimum supported volume, not a storage limit.
- Measure retention and ingestion volume before adding partitions or precomputed report tables.

Start with vertical scaling. If measurement requires multiple application instances, deploy replicas of the **same monolith**. Use shared session storage or another agreed session strategy, and database-backed job claiming so replicas do not duplicate scheduled work. This does not require service decomposition.

## 12. Requirement differences and open decisions

Use specific SRS functional rules as the design baseline where broader descriptions differ. This is a proposal, not an established document-precedence rule. Keep the following issues visible:

| Issue                          | Document difference or gap                                                                                                                   | Proposed treatment                                                                                                                             |
| ------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| Emergency severity             | SRS FR-65 requires notification for `HIGH`/`CRITICAL`; FR-66 requires emergency for critical incidents. Vision §5.6 says emergency for both. | Notify for both; guarantee automatic emergency for `CRITICAL`. Agree the `HIGH` policy before implementation.                                  |
| Ritual success                 | UC-4 and Vision discuss successful start; SRS FR-11/45 require a successful ritual. Vision says the ritual may last 24–72 hours.             | Record launch and full-session outcomes separately. HTTP acceptance is never success evidence. Agree which confirmed outcome permits `ACTIVE`. |
| Verification                   | The state exists, but UC-2 begins approval from `SUBMITTED`.                                                                                 | Do not invent an extra human approver. Decide whether verification is automatic, an explicit step, or optional.                                |
| Launch authority               | UC-4 makes the coordinator the launch actor; Vision assigns final launch sanction to the Chief Keeper.                                       | Separate Chief Keeper authorization from coordinator execution; agree how authorization is recorded and invalidated.                           |
| Report approval order          | Completion and report approval overlap in UC-5 and SRS FR-71–FR-77.                                                                          | Preserve result confirmation and report approval separately; agree whether one user action performs both.                                      |
| Capacity                       | SRS requires at least 50 active users and 100 events/minute. Vision also specifies 100 active users and 500 metrics/minute.                  | Size and test the monolith against the higher stated user and metric loads until clarified. Define sustained duration and retention.           |
| Response times                 | Vision §7 permits slower operations than the SRS and Vision §9.3.                                                                            | Use the stricter three-second screen and five-second standard-operation/save targets.                                                          |
| Framework naming               | Vision §4.5 says “Spring Framework 3.2”; §6 says Spring Boot 3.2.                                                                            | Use Spring Boot 3.2 with its compatible Spring Framework 6 generation on Java 17.                                                              |
| External authority             | Vision requires every pollen operation to use the Tree API; the SRS also requires local records and manual user actions.                     | User actions create API commands; local records reflect results. Manual UI entry does not bypass the API.                                      |
| Missing business rules         | Demand/score/KPI formulas, thresholds, conflict scope and complete transitions are absent.                                                   | Use explicit policies; agree rules or document deterministic educational substitutes.                                                          |
| Immutable audit and zero loss  | Absolute administrator immutability and zero loss exceed what one ordinary database plus four-hour backups can guarantee.                    | Agree the threat/failure model and provide the required independent protection and durability.                                                 |
| Terminal data and late metrics | Late observations, post-completion corrections and report-source amendments are not specified.                                               | Freeze accepted operational results by default; agree a controlled amendment policy instead of silently rewriting history.                     |
| Calendar outage                | Rules must be current, but maximum snapshot age is unspecified.                                                                              | Agree freshness limits; block calendar-dependent acceptance when no valid rule version is available.                                           |

## 13. Implementation approach and verification

Build complete use-case slices, not all database tables first:

1. **UC-1:** planning, calendar validation, history, submission and audit.
2. **UC-2:** pollen confirmation, verification, approval decisions and notifications.
3. **UC-3:** tasks, participants, confirmations, scheduling and readiness.
4. **UC-4:** durable ritual, metrics, corrections, incidents and emergency control.
5. **UC-5:** completion checks, report versions, approval, export and archive.

Use deterministic adapters for unavailable external systems. They must implement the same ports as real adapters and follow the same acceptance tests. The fake Pollen Tree remains behind the API abstraction; it must not introduce a second resource-accounting path.

For production implementation, use red–green–refactor TDD:

- Unit tests for policies, calculations, transitions and readiness rules.
- PostgreSQL integration tests for constraints, concurrency, migrations and audit immutability.
- API/RBAC tests for allowed and denied operations.
- Contract tests for real and fake integration adapters.
- Workflow tests for approval without reserve, failed launch, critical incident handling, recovery, closure and archive.
- Restart/retry tests for rituals, external operations and outbox work.
- Load tests for the agreed user/event/metric targets and restore tests for protected data.

**Result:** one deployable backend, one database and clear business-module boundaries, with consistent season control and replaceable external integrations—without microservices.

## 14. Inspected implementation and interface completion

This section is an implementation inventory, not release acceptance. Public business contracts are under `backend/src/main/java/com/seasonplan/<capability>/api`. Logical capabilities share one Maven artifact and one Spring application. Package boundaries are checked by architecture tests; they are not separate deployments or databases.

### 14.1 Provided and required ports

A **provided port** is a command, query or decision capability offered to callers. A **required port** describes evidence, storage or an external capability needed by its owner. An `api` package can contain both. Immutable facts are contract values, not executable services. Repositories remain private owner contracts even when they appear in a hexagonal architecture diagram.

| Owner | Inspected provided contracts | Required ports, adapters and gates |
|---|---|---|
| `season` | `SeasonPlanning` (including `SeasonTemplates`), `SeasonQueries`, `SeasonCalendarStatus`, `SeasonApprovalEvidence`, `ReservationRejection`, `SeasonLifecycle`, `OperationalSeasonControl`, `EmergencyRestrictions`, `SeasonBrowseQueries` | `ResourceEvidenceSource`, `SeasonReadiness`, `CommandTransaction`, private season/decision stores, calendar, audit and outbox. Operational commands require `OperationalSeasonEvidence` and `OperationalSeasonPolicy`; emergency operation owners call the gate backed by `EmergencyRestrictionPolicy`. See §§14.9–14.10. The bounded browse and material-history views are in §14.12. |
| `pollen` | `PollenOperations`, `PollenResources`, `LocalPollenQueries` | Private `PollenTreeClient`, `PollenIntentRepository`, `PollenDemandReceipts`, `RemoteCommandBoundary`; season facts/restrictions, audit and outbox. Versioned demand, amendment and consumption-warning policies, archived usage evidence and optional provider capabilities are required as applicable. See §14.10. The Tree remains resource authority. |
| `work` | `WorkPreparation`, `WorkQueries`, `AssignmentParticipation`, `AssignmentReplanning`, `ParticipantQueries`, `ParticipantProvisioning`, `WorkTaskQueries`, `WorkExecution` | Private task/assignment, account-link, replacement, provisioning, execution and deadline-job repositories; season facts, command transactions, audit and notification outbox. Versioned replacement, provisioning, execution and deadline policies fail closed when unconfigured. See §14.5 and §14.8. |
| `ritual` | `RitualCommands`, `RitualQueries`, pure `ReadinessEvaluation` | `RitualReadinessChecker`, `RitualAuthority`, private session/start-operation repositories, season facts/lifecycle, response facts, transaction and audit. Start/event/finish/history HTTP is wired. New launch and successful completion fail closed without approved authority. See 14.6. |
| `monitoring` | `MetricIngestion`, `MetricQueries`, `MetricHistoryQueries` | Private metric/evidence repositories and `MetricImportJobs`; `MetricAssessmentPolicy`, `MetricSourceClient`, `MetricSourcePolicy`, season facts/transaction, `MetricReactions`, audit and clock. Record/import/history HTTP and durable leased cursor polling are wired. Approved source authority and assessment policies remain required. See §14.6 and §14.8. |
| `response` | `ResponseCommands`, `ResponseQueries`, `MetricReactions`, `IncidentQueries`, `ResponseHistoryQueries` | Private incident/action/history repositories and `CorrectionEscalationJobs`; `ResponseOperationPolicy`, `CorrectionEscalationPolicy`, season facts/lifecycle, transaction, audit and outbox. Manual commands/history HTTP and durable policy-gated escalation are implemented. Approved escalation policy remains required. Recovery uses the separate season owner (§14.10). See §14.6 and §14.8. |
| `reporting` | `SeasonReporting`: generation, presentation versions, approval/completion, history/version, comparison/KPI, export, archive; `ReportHistoryQueries`; internal `ApprovedReportEvidence` | `SeasonReportingService` guards production sequencing and policies; JDBC immutable versions, owner-source adapters, real HTML/PDF exporter and bootstrap/HTTP wiring are implemented. Approved KPI/comparison/sequencing policies remain configuration prerequisites. |
| `reference` | `NaturalCalendarValidation`, `ReferenceData`; immutable request, evidence, receipt and catalog values | Private `NaturalCalendarClient` compatibility port, `CalendarEvidenceClient`, `CalendarEvidenceRepository` and versioned `CalendarEvidencePolicy`. Trusted HTTPS proposal client and persisted evidence are implemented. Approved freshness and seasonal category/role policies remain required in production. Calendar receipts link to accepted revisions (§14.8–14.9). |
| `identity` | `CurrentActorProvider`, `LocalUserAdministration`, `RecipientDirectory`, `UserReferenceQueries`, actor/permission values and `LifecycleAccessPolicy` | Private account, hashing and transaction ports. Directory facts are active account UUIDs and minimal display references, not credentials, security objects or email addresses. See §14.11. |
| `audit` | `AuditTrail`, `AuditQueries` | Private append-only JDBC storage and indexed read projection. Read-only HTTP checks the active session account in identity. No HTTP append, update or delete. See §14.11. |
| `notification` | `NotificationOutbox`, `NotificationInboxQueries` | `NotificationRecipientDirectory`, `NotificationDeliveryGateway` and `NotificationRecipientResolver` are required ports. JDBC intent resolution and per-user channel state; optional UUID-to-email settings and SMTP adapter. See §14.11. |

`bootstrap`, `workflows` and `shared` are composition/support packages. They must not acquire artificial business APIs merely to populate a diagram. `shared` must not become a shared business model.

### 14.2 Runtime assembly and dependency direction

`bootstrap/LifecycleConfiguration.java` assembles owner services, public facades, JDBC adapters and cross-module evidence adapters. Other bootstrap configurations assemble identity, audit, external pollen access and notification delivery. A composition root may refer to concrete implementations to construct them; business consumers must use provided contracts.

```mermaid
flowchart TB
    Browser[React client] --> HTTP[Authenticated HTTP adapters]
    HTTP --> Planning[season: SeasonPlanning]
    HTTP --> Preparation[work: WorkPreparation]
    HTTP --> Pollen[pollen: PollenOperations]
    Planning --> Resources[season-required ResourceEvidenceSource]
    Resources --> ResourceAdapter[workflows: PollenResourceEvidenceSource]
    ResourceAdapter --> Pollen
    Planning --> Readiness[season-required SeasonReadiness]
    Readiness --> Collector[workflows: ComputedRitualReadinessChecker]
    Collector --> SeasonFacts[season: SeasonQueries]
    Collector --> WorkFacts[work: WorkQueries]
    Collector --> Pollen
    Collector --> ResponseFacts[response: ResponseQueries]
    Collector --> Evaluation[ritual: ReadinessEvaluation]
```

This diagram shows the planning and preparation subset. See §§14.5–14.13 for installed operational, reporting, delivery and read assemblies, routes and interactions.

The readiness collector implements both `SeasonReadiness` and `RitualReadinessChecker`. It obtains immutable facts through owner APIs and passes them to the ritual domain through `ReadinessEvaluation`. The collector does not own readiness rules. Season consumes the result without importing a ritual implementation. Pollen can read `SeasonQueries` without creating a reverse implementation dependency.

Within each implemented capability:

```text
Incoming HTTP/scheduler/module caller
              |
       Provided Java port
              |
       Application orchestration ----> Domain entities/policies
              |
       Required port/interface <----- JDBC/HTTP/SMTP adapter
```

The final arrow denotes an adapter implementing the required interface. Application/domain code must not depend on that concrete adapter. Not every capability needs every adapter type.

### 14.3 Consistency and integration boundaries

Participating local owner operations share the transaction manager and `CommandTransaction` season-row lock. State, audit and outbox changes can commit together without foreign repository access. Direct module API calls are permitted in an acyclic dependency graph; not every call requires a separate workflow object.

External pollen mutations are not part of the PostgreSQL transaction. Durable intent, remote dispatch, independently saved receipt and local application are separate phases. Unknown outcomes cannot authorize blind replay or current-revision funding. Scheduled external ingestion likewise needs durable progress and idempotent owner commands; a scheduler annotation alone is not restart-safe delivery.

### 14.4 Completion and policy evidence

The backend completion task includes public command/query coverage, owner implementations, persistence, HTTP wiring, background work, proposed external clients and their tests. It excludes missing React screens and native Visual Paradigm updates. Performance, availability, live provider support, native FreeBSD operation and disaster recovery require separate operational evidence.

Historical task completion must remain truthful. Existing task PATCH completion retains its confirmed-assignment, category and state guards. The requirements do not establish a universal mandatory narrative result for every task. New execution commands can capture actual actor, time, provenance and optional result details; they must not fabricate these details for legacy rows or automatically invalidate previously completed work because a newly added field is absent.

Future updates to this inventory must replace pending entries only after the corresponding implementation, runtime wiring and relevant tests are complete. The earlier zero-HIGH/CRITICAL review concerned the reviewed safety repairs; it did not certify complete backend functionality.


### 14.5 Implemented work participation and execution slice

The work owner now provides these immutable Java contracts and additive authenticated HTTP adapters. Existing preparation routes and their JSON remain unchanged.

| Provided contract | HTTP adapter route | Implemented behavior |
|---|---|---|
| `AssignmentParticipation.confirm` | `POST /tasks/{taskId}/assignments/{assignmentId}/confirm` | Confirm an existing proposed assignment. The session supplies the actor. A participant access role alone is insufficient: the account must have a provisioned link to that assignment's participant. |
| `AssignmentReplanning.replace` | `POST /tasks/{taskId}/assignments/{assignmentId}/replace` | Operation-keyed replacement. Preserve the old assignment as `SUPERSEDED`, create a proposed replacement and save an immutable old→new link. No automatic confirmation or season-state demotion. |
| `ParticipantQueries` | `GET /work-participants`, `GET /work-participants/{id}` | Detached participant, explicit talents and provisioned availability. List filtering by talent with bounded limit/offset. Access roles never supply talent. |
| `ParticipantProvisioning` | `POST /work-participants` | Atomically provision participant facts, optional account link, provenance and audit under an approved owner authority policy. Existing identities are referenced, not created by work. |
| `WorkExecution` | `POST/GET /tasks/{taskId}/execution` | Record/query immutable START, RESULT and COMPLETE command facts, operation identity, actual authenticated actor, server recording time, provenance, policy version and observed confirmed-assignment snapshots. RESULT requires details; COMPLETE does not require a narrative or fabricated earlier START. |
| `WorkQueries`, `WorkTaskQueries` | `GET /tasks/{id}`, `GET /season-plans/{id}/task-search`, `GET /season-plans/{id}/required-work` | Task detail, bounded status/talent/current-participant search and required-category completion projection. Missing required categories are explicit incomplete entries. Historical COMPLETED status is not invalidated by missing new execution records. |

The task interval in task facts remains the planned timing/deadline evidence. The bounded and legacy filtered task reads use owner SQL as described in §14.12; unfiltered legacy arrays remain for compatibility. Directory availability means provisioned coverage, not a prediction of future free time. Initial proposals and confirmations, participant self-confirmation, task interval or talent changes, and replacement check authoritative provisioned talents and availability under participant locks. Legacy participants without a provisioned record retain the existing compatibility and scheduling guards; absence is not proof of availability. Provisioning serializes on the same participant lock.

Required owner ports are `AssignmentReplacementPolicy`, `ParticipantProvisionPolicy`, `WorkExecutionPolicy`, private repositories, `SeasonQueries`, `CommandTransaction`, `AuditTrail` and `Clock`. Bootstrap injects policy ports and supplies explicit unavailable adapters only when no approved implementation is registered. No replacement, provisioning or new execution permission matrix is silently enabled, even in the test profile. Missing policy returns HTTP 503 with `WORK_POLICY_UNAVAILABLE` and the policy name. Test-only approved policies exercise real persistence; they are not production defaults. There is no policy-management HTTP endpoint. Legacy coordinator preparation/confirmation and PATCH completion remain available under their existing authorization rules.

```mermaid
flowchart LR
    Web[Session and CSRF protected HTTP] --> Participation[work: AssignmentParticipation]
    Web --> Replanning[work: AssignmentReplanning]
    Web --> Directory[work: ParticipantQueries / ParticipantProvisioning]
    Web --> Execution[work: WorkExecution / WorkTaskQueries]
    Participation --> Link[Required: ParticipantAccountLink]
    Participation --> Season[Required: SeasonQueries / CommandTransaction]
    Replanning --> Season
    Execution --> Season
    Replanning --> ReplacementPolicy[Required: versioned AssignmentReplacementPolicy]
    Directory --> ProvisionPolicy[Required: versioned ParticipantProvisionPolicy]
    Execution --> ExecutionPolicy[Required: versioned WorkExecutionPolicy]
    Participation --> WorkDB[Owner-private JDBC persistence and atomic audit]
    Replanning --> WorkDB
    Directory --> WorkDB
    Execution --> WorkDB
```

```mermaid
sequenceDiagram
    participant HTTP as Authenticated HTTP adapter
    participant Work as Work owner command
    participant Tx as CommandTransaction
    participant Policy as Work domain / authority port
    participant DB as Work JDBC repositories
    participant Audit as AuditTrail
    HTTP->>Work: command + trusted session actor
    Work->>Policy: authority / account linkage
    Work->>Tx: execute under season-row lock
    Tx->>Work: re-read task and season
    Work->>DB: acquire sorted participant locks (participation/replacement)
    Work->>Policy: terminal, talent, availability, schedule and replay checks
    Work->>DB: save state and immutable command evidence
    Work->>Audit: append actor-bearing decision
    Tx-->>HTTP: commit immutable response (or roll back all writes)
```

Replacement and execution replay compare operation identity, full payload and actor. Changed replay is rejected. Generic assignment history retains superseded rows; confirmed scheduling and readiness exclude them. A proposed replacement supplies no confirmation evidence to fresh readiness checks. Original confirmed subject, role, talent, timestamp and new self-confirmation provenance are protected; unknown legacy confirmation details remain unknown. Prior ritual snapshots are not rewritten.

Forward migrations 019–026 add account linkage, self-confirmation evidence, participant facts, immutable replacement links, execution facts/snapshots and provisioning evidence. Runtime grants are explicit. Evidence tables deny update/delete/truncate. Confirmed assignment history cannot be retargeted or deleted. Execution participant snapshots must be written in the original event transaction and cannot be extended after commit. No historical work is backfilled with invented results, participation, actor or transaction evidence.

Validation for this slice includes PostgreSQL cross-season confirmation racing, replacement replay racing, audit-failure rollback for confirmation/replacement/completion, changed-payload replay, legacy completion, terminal freeze, unavailable policy, runtime grants and source dependency/immutability guards. This is work-slice evidence, not completion of the other pending backend capabilities in §14.1. Deadline notification production and delivery are described in sections 14.8 and 14.11. Other UC-1 to UC-5 gaps are not certified here. Reporting runtime is described in §14.7.

### 14.6 Operational owner facades and evidence

Additive routes; existing routes/JSON remain unchanged:

| Owner adapter | Routes |
|---|---|
| Ritual | `POST/GET /season-plans/{id}/ritual-sessions`; `POST /ritual-sessions/{id}/events`; `POST /ritual-sessions/{id}/finish` |
| Monitoring | `POST/GET /season-plans/{id}/measurements`; `POST /season-plans/{id}/measurement-imports` |
| Response | `POST /season-plans/{id}/response-commands`; `GET /season-plans/{id}/response-history`, `/incidents`, `/corrections` |
| Pollen | `GET /season-plans/{id}/pollen-usage`; `POST /season-plans/{id}/pollen-consumption`; `POST /pollen-consumption-operations/{id}/reconcile`. Existing `POST /pollen-operations/{id}/reconcile` remains on the lifecycle adapter. |

All adapters require an authenticated session. Mutations retain CSRF protection. Actors come from `CurrentActorProvider`, never JSON. Existing identity permission gates remain; owner policy is an additional restriction. Invalid operational owner inputs produce sanitized 400 responses. Missing ritual, metric and response policies produce capability-specific 503 codes. No controller calls a provider or repository.

`RitualCommands.Start` carries an operation UUID and plan UUID. Inside the season transaction, the owner checks the original receipt, current readiness, an unused Chief Keeper sanction for the current approval, and separate approved launch authorization from `RitualAuthority`. A receipt preserves the original participant snapshot, approved revision, actor, policy sanction identity and policy version. The durable start row links to the actor- and time-bearing Chief sanction and consumes it once. A failed attempt needs a new sanction; replay of the original operation returns its original result. Launch outcome is **STARTED**, not activation success. Later protocol/completion does not rewrite it. Changed-payload/actor replay is rejected. Protocol events preserve actual recording actors; historical actor-null events remain unknown. Times use the existing microsecond canonical representation.

Successful completion checks current revision-bound launch evidence including the linked Chief sanction and invokes `RitualAuthority.requireSuccessfulCompletion` **inside the season transaction**. The port receives current season/session facts and original sanction receipt, and must supply approved completion authority/version. Existing readiness/event/participant/emergency guards remain. Full session success and launch acceptance are separate facts. Finish audit includes session identity, outcome, authority/provenance version and trusted actor. Failure diagnostics do not require invented success authority and remain available under existing emergency diagnostic guards. The legacy direct service completion path is explicitly educational in its audit version; HTTP uses the guarded facade.

`MetricIngestion` accepts immutable observations with territory, source identity/version, metric key/unit/value and observed time. Imports are defensively copied and bounded to 1–500 observations. Supported pairs are `temperature/CELSIUS`, `humidity/PERCENT`, `pollen_density/G_PER_M3` and `migration_index/INDEX`. `INDEX` is dimensionless. Migration 044 allows the new canonical pair only with an explicit assessment; it does not rewrite old rows. Migration index is not a required legacy plan target or pinned execution setting, and it has no legacy score, range or fallback formula. The owner validates territory/catalog and stores actual receipt time/actor, target revision, rule version and assessment-policy version. Exact replay preserves original assessment/receipt. Changed observation/provenance is rejected. History returns null evidence for historical unknown provenance; it does not backfill receipts.

`MetricAssessmentPolicy` owns formula/classification, source trust and responsible-owner decisions. Its result supplies target/tolerance, score, deviation/critical classification, versions and immutable response specifications. A deviating assessment requires corrective work and an automatic alert with recipients. Critical assessments require a CRITICAL incident and alert. A reused correction key must match both the season and incident scope; an unrelated correction cannot become evidence for a new incident. New ingestion has no silent historical-formula default. Existing direct educational `MonitoringService` tests retain their formula; legacy measurements keep that historical representation. New scores/classifications survive restart. An approved assessment can explicitly request automatic CORRECTION for a deviation with incident, correction and alert. The response owner records real evidence, rejects an existing correction key bound to a different season, and calls `SeasonLifecycle`; the season checks the pinned material revision and enters CORRECTION only from ACTIVE. Already-CORRECTION does not create another transition. CRITICAL enters EMERGENCY first, and no measurement downgrades EMERGENCY. Audit links measurement, incident, correction, actor and assessment/target provenance. With no directive, there is no automatic CORRECTION. The directive is not in HTTP or provider inputs. Measurement, receipt, response, season state, audit and outbox share the season transaction. Exact observation replay does not repeat effects; invalid batches roll them back.

`ResponseCommands` is an owner-specific immutable command union, not a generic workflow engine. It supports REGISTER, CLASSIFY (severity with reason), UPDATE_DETAILS, CREATE_CORRECTION, PROGRESS, RESOLVE and REOPEN. History preserves full command/actor/time/policy/result and rejects conflicting replay. Linked incident/action plan identity is checked under the season lock. Original opening cause/consequences remain immutable. Owner incident reads for HTTP, dashboard and report sources select the latest append-only descriptive amendment ordered by `(recorded_at, operation_id)`, while command lookup preserves original opening evidence. A changed current incident is part of the stale-source check for unapproved reports; approved snapshots are not rewritten. Linked incomplete corrections still block resolution. Resolution/severity decrease never restores season status automatically.

`ResponseOperationPolicy` must approve classification, responsible identity/reachability, mitigation, dangerous transitions and authority from current facts. Missing policy denies the operation. The role gate alone does not enable it. Diagnostic reads remain usable. Approved policy implementations and verified responsible-account evidence are configuration prerequisites, not fake production adapters. No recovery/cancellation/permission matrix was invented.

Migrations001-026 are unchanged. Forward027-031 add ritual operation receipts, nullable historical protocol actor attribution, measurement assessment/provenance, response history, runtime SELECT/INSERT grants and original-transaction seals. New ritual receipts/measurement provenance must be inserted with the original session/measurement transaction. Evidence cannot be updated/deleted/truncated by runtime credentials; triggers also reject ordinary owner-role rewrites. This is not protection from a database superuser.

```mermaid
flowchart LR
    HTTP[Authenticated operational HTTP] --> RC[ritual.api RitualCommands]
    HTTP --> MI[monitoring.api MetricIngestion]
    HTTP --> RP[response.api ResponseCommands]
    HTTP --> PO[pollen.api PollenOperations]
    RC --> RA[required RitualAuthority]
    RC --> RR[private ritual repositories]
    MI --> MP[required MetricAssessmentPolicy]
    MI --> MR[private metric and evidence repositories]
    MI --> RX[response.api MetricReactions]
    RP --> ROP[required ResponseOperationPolicy]
    RP --> RPR[private response repositories]
    RX --> RPR
    RX --> SL[season.api SeasonLifecycle]
    RC --> SL
    RP --> SL
    RC --> TX[season.api CommandTransaction]
    MI --> TX
    RP --> TX
    RPR --> DB[(shared PostgreSQL; owner-private writes)]
    RR --> DB
    MR --> DB
    PO --> Safety[existing durable pollen intent / receipt / local application]
```

```mermaid
sequenceDiagram
    participant H as Authenticated metric HTTP
    participant M as MetricIngestion owner
    participant T as Season transaction
    participant P as Approved assessment policy
    participant R as Response owner
    participant S as Season lifecycle
    participant D as PostgreSQL
    H->>M: observation + trusted actor
    M->>T: lock season; begin/join transaction
    M->>D: lookup immutable source identity
    alt exact replay
        D-->>M: original observation + receipt
    else new observation
        M->>P: plan / territory / actor / receipt time
        P-->>M: versioned assessment + response specification
        M->>D: observation + receipt evidence
        M->>R: response in same transaction
        R->>D: applicable incident/correction, audit and outbox
        alt CRITICAL incident
            R->>S: enterEmergency (takes precedence)
            S->>D: state + audit
        else Explicit approved CORRECTION directive
            R->>S: assessed revision + measurement/incident/correction IDs + versions
            S->>D: transition and audit only if ACTIVE
        end
        M->>D: measurement audit
    end
    T->>D: commit all; roll back all on failure
    M-->>H: immutable original facts
```

Limits: these owner/transport slices do not complete UC-1–UC-5 release acceptance. The proposed sensor client, durable polling and escalation jobs are described in §14.8. Owner-defined CORRECTION/recovery transitions are described in §14.10. Identity-backed notices and additive SQL pages are in §§14.11–14.12; unfiltered compatibility arrays still load full results. Measured load guarantees are not established. Production launch/assessment/manual-response policies are unavailable until approved implementations are registered. No external-provider capability or FreeBSD/deployment/load proof is claimed. Pollen retains its uncertainty barrier, no-blind-redispatch, current-material funding binding and outbox-before-spend; this slice adds transport only.


### 14.7 UC-5 reporting runtime

`reporting.api.SeasonReporting` is the immutable production command/query boundary. The HTTP adapter derives `CurrentActor` from the session. Reads, generation and presentation share the planner-owner identity check: canonical creator UUID matches only the session account UUID; non-UUID legacy creator matches the username. Commands check ownership inside the owning plan transaction before reading report content or writing new versions. New entries retain the authenticated username in the established report and audit actor fields. Approval and archive use their existing explicit permissions. All routes below are additive; no existing REST route or JSON envelope was replaced.

| Route below `/season-plans/{plan}/reports` | Operation |
|---|---|
| POST root, body `{title}` | Generate current source draft and blockers |
| POST `/presentation`, body `{sourceReportId,title}` | New presentation-only version; retain the selected source snapshot |
| POST `/{report}/approve` | Recheck current source facts and approved sequencing policy; approve and initially complete atomically |
| GET root / GET `/versions/{version}` | Immutable version history / selected version (approved preferred) |
| GET `/comparison` / GET `/versions/{version}/kpis` | Comparison requires an approved policy. KPI reads return results captured with that version; missing stored KPI evidence is unavailable. |
| GET `/versions/{version}/export?format=HTML|PDF` | Approved stored snapshot only; attachment |
| POST `/archive` | Existing archive permission; latest revision must be approved |

`ReportSourceAdapters` implements public required contracts `RequiredTaskResults` and `CatalogVersionProvider` through `WorkTaskQueries` and `SeasonQueries`, not foreign repositories. Missing required categories remain incomplete blockers, with deterministic projection identities (not fabricated completed work). Legacy completed task statuses remain valid without invented narrative results. Catalog evidence is the season's pinned execution-rule version. Metrics, rituals, incidents/corrections and authoritative pollen usage come through their existing owner APIs. Snapshot equality includes material revision, catalog, targets, work and operational facts. The season transaction serializes local commands; it does not lock the external Pollen Tree. External usage version is the received authoritative snapshot, not a distributed-transaction guarantee.

`ReportPolicy` and `SeasonPlan.complete` now permit initial completion from **ACTIVE or CORRECTION** as UC-5 requires. EMERGENCY is not a completion path. Missing final facts, critical incidents, unfinished required work/corrections or ritual work block approval. Approval rechecks source equality and latest draft. A presentation edit cannot silently refresh source facts. Approved exports never read live sources. No report-source history is retroactively manufactured.

Migration032 appends `season_report_versions` (the old migration002 export table is preserved). Each draft remains immutable; approval appends the approved representation of that same identity/version. Database guards reject changed approval content, nonlatest drafts, UPDATE/DELETE/TRUNCATE; runtime receives explicit SELECT/INSERT only. The report append, approval audit, season state and completion audit share `CommandTransaction`. This protects against ordinary runtime/owner edits, not privileged PostgreSQL administrators. No outbox event or recipient rule was invented for undefined reporting notification semantics.

`KpiPolicy`, `ComparisonPolicy`, and `ReportSequencingPolicy` expose owner rule versions. Production defaults explicitly deny their decisions with `REPORT_POLICY_UNAVAILABLE` (503). Sequencing policy must approve whether result confirmation and report approval can be combined; its version is recorded in approval audit. No unapproved formula or comparison horizon is a production API default. Legacy `Snapshot.kpis`, `ReportPolicy.historical` and direct legacy owner approval remain explicitly educational compatibility paths used by existing tests, not calls made by the production facade. Installed KPI/comparison implementations must supply approved rules. A configured KPI policy calculates role results from detached captured facts, including confirmed task participation and ritual participant roles. Complete source drafts store the policy version and calculated results; approval and presentation-only versions preserve them. KPI reads and approved HTML/PDF exports use stored evidence, not a new calculation. Factual drafts and exports without stored KPI evidence remain available; historical KPI, attribution or policy versions are not backfilled.

`SnapshotReportExporter` uses PDFBox3 (a library, no new runtime service). It embeds PDFBox's redistributable Liberation Sans classpath font. HTML escapes data and declares UTF-8. PDF preserves Cyrillic, wraps by measured font width and paginates. A glyph absent from the bundled font produces an explicit error, never a codepoint substitute or silent text loss. Export contains stored source facts and provenance, not inferred formulas. Font licensing remains in PDFBox's bundled LICENSE/NOTICE.

```mermaid
flowchart LR
  HTTP[ReportingController + session actor] --> API[reporting.api.SeasonReporting]
  API --> Owner[SeasonReportingService / SeasonReportService]
  Owner --> Policies[KpiPolicy / ComparisonPolicy / ReportSequencingPolicy]
  Owner --> Repo[private JdbcSeasonReportRepository]
  Owner --> Export[SnapshotReportExporter / PDFBox]
  Owner --> Required[RequiredTaskResults / CatalogVersionProvider]
  Required --> Adapter[ReportSourceAdapters]
  Adapter --> Work[work.api.WorkTaskQueries]
  Adapter --> Season[season.api.SeasonQueries]
  Owner --> Facts[ritual / monitoring / response / pollen owner APIs]
  Owner --> Lifecycle[season.api.SeasonLifecycle]
  Owner --> Tx[CommandTransaction + AuditTrail]
```

```mermaid
sequenceDiagram
  actor Keeper
  participant HTTP as ReportingController
  participant Report as SeasonReportingService
  participant Policy as ReportSequencingPolicy
  participant Sources as Owner APIs
  participant DB as report JDBC / season transaction
  Keeper->>HTTP: approve selected report
  HTTP->>Report: plan/report + trusted actor
  Report->>DB: acquire season command transaction
  Report->>Policy: approved version + confirmation/approval decision
  Policy-->>Report: decision or unavailable
  Report->>Sources: current material/catalog/work/operational/pollen facts
  Report->>Report: latest draft + blockers + snapshot equality
  Report->>DB: append frozen approved version + policy-version audit
  Report->>DB: complete ACTIVE or CORRECTION + completion audit
  DB-->>Keeper: atomic commit (or all rollback)
  Keeper->>HTTP: export approved version
  HTTP->>Report: version + HTML/PDF
  Report->>DB: read stored approved snapshot
  Report-->>Keeper: escaped HTML / valid paginated embedded-font PDF
```

Evidence: reporting domain/service, HTTP/security and real PostgreSQL tests cover CORRECTION completion, source-stale rejection, persisted restart reads, completion-audit rollback, runtime delete denial and immutable versions. Export tests parse PDFs, extract Cyrillic text, check embedded fonts and multiple pages; HTML escaping is checked. Full build evidence is recorded in the reporting phase delivery artifact, not inferred from earlier operational counts. Account-directory and scheduled jobs are described in separate sections below. This implementation does not verify a live provider or supply approved production reporting policies.

### 14.8 External data and durable owner jobs

The OpenAPI 3.0.3 resources under `backend/src/main/resources/openapi/` are **PROPOSED**, not verified provider contracts: `calendar-v1-proposed.json` defines `POST /api/v1/calendar/validations`, `metrics-v1-proposed.json` defines `GET /api/v1/observations`, and `pollen-tree-v1-proposed.json` describes the existing Tree adapter's relative routes.

The new calendar and metric clients use `TrustedJsonClient`: configured HTTPS origin, `X-API-Key`, certificate and host verification, TLS 1.2 or later, no redirects, bounded response bytes and a whole-response deadline. Its loopback HTTP factory is test-only; runtime never uses it. Provider errors omit bodies and credentials.

**Reference:** `ReferenceData` provides calendar evaluation, immutable receipt lookup, metric key/unit identifiers and bounded territory-evidence pages. Private required ports are `CalendarEvidenceClient`, `CalendarEvidenceRepository` and versioned `CalendarEvidencePolicy`. Migration 033 stores the exact evaluated request, contract and rule versions, snapshot ID, issue and validity times, findings, receipt time and acceptance-policy version. It protects receipt identity and validity, with SELECT/INSERT-only runtime grants. Territory evidence shows historical evaluated scope, not an authoritative territory directory. It does not supply invented names or time zones.

Additive authenticated routes: GET `/reference/metrics`, GET `/reference/territory-evidence?limit=50&offset=0` (limit 1–100), POST `/reference/calendar-validations` and GET `/reference/calendar-evidence/{id}`. POST requires session CSRF. Missing provider or policy returns HTTP 503 `REFERENCE_UNAVAILABLE` and a safe capability name. Configure `seasonplan.calendar.base-url`, `api-key`, optionally `timeout-ms` (default 3000 ms) and `max-body-bytes` (default 262144, maximum 2000000), and supply an approved `CalendarEvidencePolicy` bean. With an origin configured, planning uses this owner even in `dev` or `test`. Without an origin, the explicit `dev`/`test` fake and production denial remain. The planning boundary receives findings and the actual receipt from `ReferenceData`. The season owner records the receipt on the accepted material revision (§14.9).

**Metric source:** `MetricSourceClient` maps scoped pages with stable source/event IDs, source version, plan, territory, metric/unit/value/time and bounded opaque cursor. `MetricSourcePolicy` must supply approved source/plan authority and constrained system `CurrentActor`; `MetricAssessmentPolicy` separately owns assessment/source evidence. No production actor/permission set is invented. Migration034 stores cursor, next-run,120-second lease/token, attempts and last policy/error evidence. Source job identity is immutable; runtime updates progress columns only. `MetricImportService` claims via SKIP LOCKED, authorizes before remote access and fetches outside the season transaction. It then locks/rechecks the lease, imports through `MetricIngestion`, appends actual system/source-version/claim/policy audit and advances the cursor in the same transaction. Failure retains the old cursor. Restart replays stable source identities; changed payload remains a conflict. Empty pages can advance with audit. No provider retention/replay/no-loss guarantee is inferred.

Configure `seasonplan.metric-source.base-url`, `api-key`, `plan-id`, `name` and approved source and assessment policy beans. Optional settings: `poll-seconds` (60–300, default 60), `batch-limit` (1–500, default 100), and the transport settings described above. `MetricSourceConfiguration` provisions one stable configured plan/source job at startup without resetting its cursor. `MetricImportScheduler` runs with a 60-second fixed delay and processes at most 10 single-page claims per pass. The stored poll interval sets the next eligibility time, not a delivery-time guarantee. The retry delay is capped at 300 seconds. Failure records `SOURCE_IMPORT_UNAVAILABLE`, not a provider body or a success receipt.

**Deadline/escalation:** owner-local `TaskDeadlineService` and `CorrectionEscalationService` use separate private repositories/tables, not a generic workflow engine. Migration035 creates durable jobs/immutable claim-bound receipts with scope/identity/lease guards and narrow grants. Each scheduler seeds at most100 missing live jobs and processes at most10 claims. Enable with `seasonplan.deadline-jobs.enabled=true`. Versioned `TaskDeadlinePolicy` / `CorrectionEscalationPolicy` must supply approved timing, recipients, notice identity, next-run and constrained system actor; defaults are unavailable. Missing rules persist `POLICY_OR_DELIVERY_UNAVAILABLE` and bounded retry. No educational cadence is promoted.

Pure terminal eligibility/future-next-run validation is in `work.domain.TaskDeadlineRules` and `response.domain.CorrectionEscalationRules`. Workers reread subject and season under the season transaction. Terminal cleanup needs no unavailable notification policy and records observed terminal facts, not fabricated policy/actor authority. Actual decision receipts include subject snapshot text, policy/actor, notice identity and scheduling facts. Outbox, audit, receipt and progress commit together. Policy notice keys deduplicate repeated identical alerts. Legacy task completion needs no new narrative result.

Optional pollen lookup/amendment/release was not enabled: real adapter capabilities and approved policies remain missing. The proposed contract preserves existing relative Tree routes and PENDING/CONFIRMED/REJECTED JSON. Generic404/unknown never proves absence or authorizes redispatch. Existing durable intent/receipt/local-application phases, uncertainty barrier and resource authority remain unchanged.

```mermaid
flowchart LR
  HTTP[ReferenceController / authenticated session] --> Ref[reference.api.ReferenceData]
  Planning[reference.api.NaturalCalendarValidation] --> Compatibility[Legacy calendar adapter when origin configured]
  Compatibility --> Ref
  Ref --> Policy[CalendarEvidencePolicy]
  Ref --> Calendar[CalendarEvidenceClient / trusted HTTPS]
  Ref --> Evidence[private immutable JDBC calendar evidence]
  Poll[MetricImportScheduler] --> Import[MetricImportService]
  Import --> Trust[MetricSourcePolicy / constrained actor]
  Import --> Source[MetricSourceClient / trusted HTTPS]
  Import --> Ingestion[monitoring.api.MetricIngestion]
  Import --> Cursor[private leased JDBC cursor jobs]
  Schedulers[Owner deadline / escalation schedulers] --> Owners[Work / response owner services]
  Owners --> Rules[Owner pure terminal / next-run rules]
  Owners --> Policies[Versioned timing / recipient / actor policies]
  Owners --> Jobs[Owner-private JDBC jobs / immutable receipts]
  Import --> Tx[Season transaction / audit]
  Owners --> Tx
  Owners --> Outbox[notification.api.NotificationOutbox]
```

```mermaid
sequenceDiagram
  participant Scheduler
  participant Job as MetricImportService
  participant DB as PostgreSQL
  participant Policy as Source authority policy
  participant Remote as PROPOSED metric provider
  participant Owner as MetricIngestion
  Scheduler->>Job: bounded poll
  Job->>DB: claim due job / token / lease
  Job->>Policy: source-plan authority / system actor / version
  Policy-->>Job: explicit decision or unavailable
  Job->>Remote: GET bounded page / durable cursor outside season transaction
  Remote-->>Job: scoped observations / source version / next cursor
  Job->>DB: begin season transaction / lock and recheck claim
  Job->>Owner: import stable source identities
  Owner->>DB: observations / provenance / reactions / audit
  Job->>DB: system import audit / cursor advance / release lease
  DB-->>Job: commit all or rollback all
  Note over Job,DB: Failure retains cursor; expired lease cannot commit; restart reclaims safely
```

```mermaid
sequenceDiagram
  participant Caller as Reference HTTP or legacy calendar adapter
  participant Ref as ReferenceDataService
  participant Policy as CalendarEvidencePolicy
  participant Remote as PROPOSED calendar provider
  participant DB as CalendarEvidenceRepository
  Caller->>Ref: evaluate exact request
  Ref->>Policy: require rule version
  Ref->>Remote: POST validation via CalendarEvidenceClient
  Remote-->>Ref: evaluated request, versions, validity and findings
  Ref->>Ref: check request scope and validity
  Ref->>Policy: check freshness and acceptance
  Ref->>DB: insert immutable receipt
  Ref-->>Caller: receipt (planning receives findings and receipt identity)
  Note over Ref,DB: Failed checks produce no accepted receipt
```

```mermaid
sequenceDiagram
  participant Scheduler as Task or correction scheduler
  participant Owner as Work or response owner
  participant DB as Owner JDBC jobs and transaction
  participant Policy as Approved owner policy
  participant Outbox as NotificationOutbox
  Scheduler->>Owner: seed and process bounded due jobs
  Owner->>DB: claim with token and lease
  Owner->>DB: lock season, recheck claim, reread subject and season
  alt Terminal subject or season
    Owner->>DB: record terminal facts and finish job without notification
  else Live subject and season
    Owner->>Policy: evaluate timing, recipients and system identity
    Owner->>Owner: validate next run
    opt Decision has recipients
      Owner->>Outbox: enqueue with stable notice identity
    end
    Owner->>DB: append audit and receipt, advance progress
  end
  Note over Owner,DB: Commit together; on failure roll back and schedule retry
```

Tests cover local-stub mapping, denial, malformed and wrong-scope evidence, body limits, timeout and redirects. Configured-context, PostgreSQL, security and architecture tests cover runtime selection, leases, restart, rollback, duplicate notices, terminal cleanup, grants, session and CSRF. The retained Java 17 `clean verify` passed 645 tests; the delivery report records its evidence. These tests do not verify live providers or deployment. Accepted-plan receipt linkage is described in §14.9. Identity-backed delivery of job notices is described in §14.11.

### 14.9 UC-1 to UC-3 planning and readiness evidence

- Existing plan routes and JSON shapes remain. Single-plan GET, creation, copy, and successful PATCH return a no-store response with a strong opaque `ETag`. Plan PATCH accepts exactly that quoted token in `If-Match`. Missing, malformed (including weak/wildcard/list), and stale tokens produce `428 PLAN_EDIT_TOKEN_REQUIRED`, `400 PLAN_EDIT_TOKEN_INVALID`, and `412 PLAN_EDIT_TOKEN_STALE`. The owner checks permissions/ownership and compares the token inside the season transaction before applying material. The existing React form keeps the token with the plan it loaded, not in a latest-token cache. Clients without a token must load the plan before editing.
- Migration 036 gives existing rows an edit version without creating business history. A successful plan write changes this version even when only status/checklist changes or material is unchanged. Material revision remains independent: reordering and no-op edits do not make a new material revision, and current-material funding remains revision-bound. JDBC reads an edit snapshot consistently across the plan and its child rows.
- A planning request may include `schedule` with `seasonPeriod`, `launchWindow`, and `completionWindow`. Each named interval has local `start` and `end` with start strictly before end. No time zone, ordering between the named intervals, or meaning of the legacy unordered `timeWindows` is inferred. Production legacy requests require an approved `LegacyScheduleMapping` or, for a material no-op, retain the named schedule already present on the snapshot. Explicit `dev`/`test` can keep unclassified legacy windows without pretending they supply the three roles. The optional `schedule` is part of `SeasonDraft`, `SeasonFacts`, material history and the exact proposed calendar scope. It does not add a field to the existing success JSON.
- Draft create, edit and copy, plus submit, verify and approve, evaluate `SeasonWindowConflictPolicy` with immutable material/status facts while holding the window lock. Scope, status selection, operative windows and interval boundaries belong to the versioned policy. Other JDBC plan writes take the same advisory lock after the plan lock. There is no global or territory choice in production by default. The old territory/half-open rule remains an explicit educational adapter in `dev`/`test`; it selects non-draft live peers. Production needs an approved `SeasonalCatalogPolicy` for categories and roles. Plans pin its version separately from execution settings. Old missing or educational catalog provenance does not authorize production planning/launch.
- GET `/season-plans/{id}/material-history` uses the same chief/owning-planner authority as review history. POST `/season-plans/template-search` accepts planning parameters and returns permitted archived candidates and the ranking policy version. POST `/season-plans/{id}/copy-draft` uses the archive access policy and creates a new `DRAFT`, owner, revision, checklist, catalog pin and calendar validation. It never transfers approval, funding, work, ritual, or terminal-state evidence. A planner role alone does not grant template access, and there is no default ranking or template access policy. Session authentication and CSRF continue to apply.
- Migration 037 appends planning acceptance at each accepted save/review stage and readiness evidence at `RITUAL_READY`. A record identifies the plan, material revision, edit version, actor and time. Planning decisions capture conflict and schedule provenance and, when configured, link an actual calendar receipt. Database guards require same-transaction plan writes, exact request/material scope and provider validity. Readiness uses the approval-linked receipt and stores the actual catalog/rule versions, funding observations, work/assignment facts, checklist, conditions and blockers. Evidence tables grant runtime SELECT/INSERT only and reject mutation and truncation. Old rows do not acquire retrospective evidence.
- GET `/season-plans/{id}/readiness` still evaluates current facts and writes no assessment. Launch and successful ritual completion recheck current facts under the season lock; an earlier ready status or evidence row is not launch authority. Reference rechecks exact scope, validity, findings and the current approved freshness policy without a new provider request. Expiry, absence and changed policy block planning-dependent launch. A Chief Keeper may request an explicit policy-gated renewal of linked calendar evidence (§14.14); no automatic renewal or inferred approval-condition authorization is permitted. The existing explicit `VERIFIED` stage, reservation guards and configured ritual-start/success authority remain.

```mermaid
flowchart LR
    HTTP[LifecycleController / authenticated session] --> Season[SeasonPlanning / SeasonTemplates]
    Season --> Locks[CommandTransaction / JDBC season and window locks]
    Season --> Policies[Versioned mapping / conflict / template ports]
    Season --> Catalog[Versioned SeasonalCatalogPolicy]
    Season --> Ref[NaturalCalendarValidation / ReferenceData]
    Season --> Store[Private JDBC material / acceptance / readiness records]
    Season --> Collector[SeasonReadiness / ComputedRitualReadinessChecker]
    Ritual[RitualCommands] --> Collector
    Collector --> Scope[SeasonCalendarStatus]
    Scope --> Store
    Scope --> Ref
    Collector --> Facts[Current work / pollen / response owner APIs]
    Collector --> Rules[Ritual ReadinessEvaluation]
```

```mermaid
sequenceDiagram
    participant Form as Form / original snapshot
    participant HTTP as LifecycleController
    participant Season as Season owner
    participant DB as PostgreSQL
    participant Policy as Versioned windows policy
    participant Cal as ReferenceData / calendar client
    Form->>HTTP: GET plan
    HTTP-->>Form: same plan JSON + ETag
    Form->>HTTP: PATCH with snapshot If-Match
    alt missing or malformed token
        HTTP-->>Form: 428 or 400; no edit command
    else one valid token
        HTTP->>Season: edit with trusted actor and expected version
        Season->>DB: lock plan row, check owner and compare version
        alt stale version
            HTTP-->>Form: 412; no material write
        else current snapshot
            Season->>DB: lock window decision scope
            Season->>Policy: current peers and proposed scope
            Season->>Cal: evaluate exact typed material
            Cal-->>Season: scoped receipt and validity, or rejection
            Season->>DB: atomically save plan, material, acceptance and audit
            HTTP-->>Form: same plan JSON + next ETag
        end
    end
```

```mermaid
sequenceDiagram
    participant Caller as Coordinator or ritual owner
    participant Season as Season command transaction
    participant Live as Current readiness collector
    participant Ref as Approval receipt / ReferenceData
    participant DB as Private JDBC records
    Caller->>Season: mark ready or launch
    Season->>DB: lock season row
    Season->>Live: inspect current dependencies
    Live->>Ref: validate exact approved scope and current freshness policy
    Live-->>Season: current facts, rule versions, blockers
    alt mark ready and no blockers
        Season->>DB: write new RITUAL_READY state, evidence and audit
    else launch and no blockers
        Season->>DB: write ritual start under existing authority guards
    else missing or stale evidence
        Season-->>Caller: deny; no successful decision is written
    end
    Note over Live,DB: Readiness GET computes facts without creating an evidence row
```

This planning slice does not enable unconfigured production policy or verify provider support. See §§14.11–14.12 for notification identity resolution and bounded list queries. The resource and operational commands are described in §14.10. Do not treat this inventory as full UC-1 to UC-5 release acceptance.

### 14.10 Resource decisions and operational season control

| Additive HTTP route | Provided owner decision or view |
|---|---|
| POST `/season-plans/{id}/pollen-demand` | Calculate positive integer grams for the named material revision. Return the decision version, actor, time, operation identity and number of archived usage inputs. |
| GET `/season-plans/{id}/pollen-resources` and GET `/pollen-capacity` | Read latest and authoritative confirmed agreements separately, current material revision, known local binding revision and unresolved-operation identity; read versioned provider capacity. These are not local inventory or a promise of future availability. |
| GET `/season-plans/{id}/pollen-operations/{operationId}` | Read the local durable phase for a reservation, amendment or consumption, with revision and known reservation identity. This read does not query the provider, settle uncertainty or grant funding. |
| POST `/season-plans/{id}/pollen-reservations/{reservationId}/amend` | Request a changed pending volume with an explicit client operation ID and reason. Returns the reservation and durable operation status. Existing reconciliation routes remain the recovery path. |
| POST `/season-plans/{id}/operational-decisions` | Execute one named decision: `ENTER_CORRECTION`, `STABILIZE`, `RESUME`, `RECOVER_TO_ACTIVE`, `RECOVER_TO_CORRECTION`, or `CANCEL`. No arbitrary target status or caller success assertion. |

Existing reservation, usage, consumption and planning routes and JSON are unchanged. New routes require an authenticated session, and commands require CSRF. The HTTP adapter uses the session actor, not an actor or role supplied in the body. Resource calculations and amendments retain the existing reservation-request permission; the formula and amendment policy must also accept the supplied scope. Operational authorization and emergency classification have no built-in permission matrix. Missing policy or capability returns unavailable, explicit denial returns forbidden, and no successful receipt is written for a denied decision.

`PollenDemandPolicy` evaluates immutable current material and known approved archived usage through `PollenDemandHistory`. Selection of relevant history and sufficiency are policy decisions. The workflow adapter supplies `ApprovedReportEvidence` from reporting and verifies that the source season is archived and the snapshot has real usage for its material revision. This is an in-process adapter; the pollen module has no source dependency on reporting and reporting still reads live usage through `PollenOperations`. Calculation stores the exact input, material revision, policy version, result, actor and time with the audit row. A calculation is not a reservation, a funding binding or a stock update. Missing history is not fabricated. Archived history is currently collected without general paging.

The optional `PollenAmendmentClient` contract supports either an in-place pending amendment or an **atomic** pending replacement. The provider must compare the original pending identity and previous amount, maintain stock authority, and return an exact operation receipt. For replacement, the provider must retire the old pending agreement as part of the same mutation. The owner never calls ordinary reservation POST to emulate replacement. It does not amend a confirmed agreement or dispatch a compensating release. The existing HTTPS Tree adapter does not implement either capability or cancellation clearance. An approved versioned `PollenAmendmentPolicy` alone cannot enable the operation.

Amendment uses the existing pollen intent journal and cross-kind unresolved barrier. It captures the current binding, original and revised grams, actor/reason, provider nonce, policy and capability versions before mutation. Mutation occurs outside the database transaction. A timeout, generic 404, mismatched receipt or empty exact lookup leaves uncertainty; retry cannot redispatch. A validated receipt commits before local binding/audit/application. A late receipt cannot bind an old request to new material. Only a proven atomic replacement can bind its new reservation identity and supersede the old one. A new confirmed agreement still needs a current funding confirmation before it can support readiness. `PollenConsumptionWarningPolicy` selects a version before dispatch; its receipt-based notices, the consumption audit and local application commit together. Only the explicit `dev`/`test` adapter retains the old educational thresholds. Legacy unsettled consumption with no pinned version needs an approved legacy application policy, not invented historical warning provenance.

`OperationalSeasonControl` uses a snapshot edit token and an exact, actor-bound operation ID. The season owner locks the row, checks the token, gets current metric, incident, correction and ritual facts through `OperationalSeasonEvidence`, and applies the state-specific guards and `OperationalSeasonPolicy`. `STABILIZE` records evidence only. Resume or emergency recovery requires a same-plan stabilization receipt tied to the same edit token, state and unchanged owner evidence. Current critical incidents block recovery; recovery into operational work cannot substitute for successful ritual activation. Critical incidents still force EMERGENCY atomically via the existing response path. No automatic restore follows incident closure or decreased severity. HIGH treatment and any return-to-preparation transition are not resolved by this slice. `CANCEL` needs explicit authority, no running ritual or critical incident, a settled local journal and exact affirmative provider clearance for the plan. Provider not-found is not clearance. Cancellation does not release remote resources. Terminal data remain frozen.

Emergency restrictions run in the existing producer transaction for new reservation mutations, ritual event recording, work start and new or legacy work completion. The gate evaluates the actual operation, subject and actor. Allowed emergency mitigation is audited with policy version and rationale. Read-only diagnostics, incident/correction handling and ritual failure recording remain available under existing guards. Ritual start, successful completion and consumption remain blocked in EMERGENCY independently of the restriction policy.

```mermaid
flowchart LR
  Session[Authenticated workflow HTTP] --> Season[OperationalSeasonControl]
  Session --> Resources[PollenResources]
  Season --> Source[Season-required OperationalSeasonEvidence]
  Source --> Adapter[Workflow evidence adapter]
  Adapter --> Owners[MetricIngestion / ResponseQueries / RitualQueries]
  Adapter --> Resources
  Resources --> History[Pollen-required PollenDemandHistory]
  History --> Reports[Workflow archive adapter / ApprovedReportEvidence]
  Resources --> Tree[PollenTreeClient / optional amendment and clearance]
  Season --> Rules[OperationalSeasonPolicy]
  Resources --> PRules[Pollen demand / amendment / warning policies]
  Owners --> Lifecycle[SeasonLifecycle / mandatory critical emergency]
  Season --> SDB[Private operational receipts and audit]
  Resources --> PDB[Private demand receipts / existing pollen journal]
```

```mermaid
sequenceDiagram
  participant H as Authenticated caller
  participant S as Season control owner
  participant E as Owner evidence and policy
  participant DB as PostgreSQL
  H->>S: explicit decision / edit token / operation ID
  S->>DB: lock season, check replay and current snapshot
  S->>E: read current facts and evaluate policy
  alt Approved and evidence matches
    S->>DB: write guarded transition if any, immutable receipt and audit
    DB-->>S: atomic commit
    S-->>H: accepted decision receipt
  else Missing, stale or denied
    S-->>H: reject; no successful evidence
  end
```

```mermaid
sequenceDiagram
  participant C as Caller
  participant P as Pollen owner
  participant DB as Durable pollen journal
  participant T as Optional trusted provider capability
  C->>P: amend a pending reservation
  P->>DB: lock season; pin versions and current binding; commit intent
  P->>T: compare-and-amend outside transaction, once
  alt Valid exact receipt
    T-->>P: pending agreement / exact operation correlation
  else Outcome unknown
    P->>DB: retain uncertain phase and cross-kind barrier
    P->>T: reconcile by exact operation lookup only
  end
  P->>DB: store validated receipt; later apply and audit under season lock
  Note over P,T: No unsupported route, blind retry or stock inference
```

Migrations 038–040 add immutable season/demand receipts with narrow runtime grants, extend the existing journal with amendment evidence guards and extend the audit action constraint. They do not rewrite earlier migrations or backfill decisions. This slice does not verify a real Tree amendment, lookup, clearance or release protocol. Audit and notification are described in section 14.11. The independent UC-1–UC-5 review and deployment evidence remain separate.

### 14.11 Identity-backed notifications and audit queries

Before Spring route authorization, the identity session filter checks that the session account UUID still exists and is enabled. A retained session does not grant disabled accounts access to legacy, current or administrative operations. The filter does not replace endpoint role or ownership checks. `RecipientDirectory` returns active UUIDs for a business role. `UserReferenceQueries` resolves an active account UUID to a minimal immutable display reference. Neither exposes password hashes, security principals or mail addresses. `IdentityNotificationRecipientDirectory` is a workflow adapter for the notification-owned `NotificationRecipientDirectory`: it accepts an exact role token or a real UUID, not usernames, participant labels or email addresses. The adapter calls identity public APIs; notification does not query identity repositories.

`NotificationOutbox` stores logical target intents, not evidence of delivery. The worker claims committed intents and snapshots active membership on first successful resolution. It materializes one row per `(event, user UUID, channel)`. Overlapping role and direct intents cannot add duplicate deliveries. Already resolved roles are not replayed for future members. Missing recipients retry with bounded backoff to the original 24-hour expiry; no fake inbox item is made. An inactive account is not eligible for channel delivery. Inbox entries and the in-app result commit together. SMTP has its own attempt/result and retains the configured transport and UUID-to-address settings; a role alias is not a user or a substitute address. A send followed by loss of the local result can repeat SMTP delivery. No exactly-once guarantee is made.

- Submit writes the approval request to `CHIEF_GUARDIAN` alongside the state and audit entry. Existing review decision and response role/user intents are retained.
- An authoritative insufficient-capacity denial creates a planner/requesting or confirming actor notice. The remote denial is stored before local audit/outbox application; retry of the same operation reuses the stored denial and stable notice ID, without redispatch. The proposed Tree response requires exact `pollen-tree-v1` / `INSUFFICIENT_CAPACITY` evidence; a generic validation denial or missing response is not a deficit. Actual provider support is unverified.
- A proposed assignment or replacement creates a confirmation notice for its provisioned participant account, or a follow-up for the assigning coordinator if no link exists. Confirmed assignments do not create these notices. These are historical proposal alerts, not evidence the assignment is still unconfirmed when read.
- Task deadlines and correction escalation use the durable owner jobs in section 14.8. Their approved policies must provide the notice identity, timing, recipients and trusted actor. A missing policy does not send reminders. Existing critical metric and incident notices use the same delivery resolution.

`GET /notifications` returns the same newest-first array (up to 50) for the session UUID only. Supplied recipient parameters or headers cannot choose a different inbox. `GET /audit-log` is read-only for active authenticated users (Vision 5.9); the legacy season review-history route and its narrower Chief/owner check are unchanged. Audit results are ordered by `(createdAt DESC, id DESC)` with `items` and `hasMore`; use `limit` (1 to 100, default 50) and `offset` (0 to 100,000). Exact optional filters are `seasonPlanId`, `objectId`, `actorId`, and `action`. `from` is inclusive and `to` exclusive (ISO-8601 instants). Offset pages are not a frozen snapshot across concurrent writes.

Migration 041 preserves legacy delivery/inbox data and does not re-send historical terminal role deliveries. It carries forward matching UUID delivery state and pending unresolved intents, adds due/expiry indexes and a user/evidence guard for new inbox rows, and narrows runtime grants. Migration 042 adds object filtering and a versioned SHA-256 payload seal on new audit rows. Historical audit records are unchanged: the stored season remains their available object anchor, and they have no new seal. Existing audit mutation/truncate guards and grants remain. The seal is not protection against a privileged administrator or a storage disaster.

```mermaid
flowchart LR
  Producers[Season / pollen / work / response] --> Outbox[notification provided: NotificationOutbox]
  Worker[Notification worker] --> RecipientPort[notification required: NotificationRecipientDirectory]
  Adapter[IdentityNotificationRecipientDirectory] -. implements .-> RecipientPort
  Adapter --> Roles[identity provided: RecipientDirectory]
  Adapter --> Users[identity provided: UserReferenceQueries]
  Worker --> Delivery[notification required: NotificationDeliveryGateway]
  Delivery --> Channels[JDBC inbox / configured SMTP]
  InboxHTTP[GET /notifications] --> Inbox[notification provided: NotificationInboxQueries]
  AuditHTTP[GET /audit-log] --> Users
  AuditHTTP --> Audit[Audit owner: AuditQueries]
  Producers --> Append[Audit owner: AuditTrail]
```

```mermaid
sequenceDiagram
  participant Owner as Command owner
  participant DB as PostgreSQL
  participant Worker as Notification worker
  participant Identity as Identity directory
  participant SMTP as Optional SMTP
  participant HTTP as Session HTTP adapters
  participant User as Authenticated user
  Owner->>DB: Commit business update, audit, outbox intent
  Worker->>DB: Lock due intent
  Worker->>Identity: Resolve active UUIDs for intent
  alt No active recipient
    Worker->>DB: Retry or expire intent
  else Active recipients
    Worker->>DB: Commit deduplicated UUID / channel rows
    Worker->>DB: Insert inbox item and commit in-app result
    Worker->>SMTP: Try separately with UUID-to-email mapping
    Worker->>DB: Commit email result or retry schedule
  end
  User->>HTTP: GET /notifications (session)
  HTTP->>Identity: Check session account is still active
  HTTP->>DB: Read own inbox through NotificationInboxQueries
  HTTP-->>User: Existing notification array
  User->>HTTP: GET /audit-log with filters (session)
  HTTP->>Identity: Require active session account
  HTTP->>DB: Read only through AuditQueries
  HTTP-->>User: Filtered page
```

Bounded list and dashboard queries are described in §14.12. This delivery does not add screens or establish deployment or load evidence. Policy configuration, live provider proof, broader integration acceptance and operational controls remain separate from the implemented notification and audit seams.

### 14.12 Bounded season queries and dashboard

The existing list and history routes keep their array JSON. The following additive read routes use the same session authentication and require an active account. Material history retains the Chief Guardian/planner-owner restriction. The report page and existing report reads share the report role and owner check. The owner-scoped generate and presentation commands use the same identity rule under the plan lock without changing the recorded actor fields (§14.7). Read access does not grant approval or archive authority. Reads on an unknown season return 404; authentication or access failures do not fall back to a different season or user.

| GET route | Owner contract | Filter and stable order |
|---|---|---|
| `/season-plans/search` | `SeasonBrowseQueries` | `status`, exact `territory`, exact persisted `user` (creator or last editor), `q` (exact UUID or literal case-insensitive season-type prefix). Updated time and UUID descending. |
| `/season-plans/{id}/material-history/page` | `SeasonBrowseQueries` | Material revision ascending; each result is an immutable stored snapshot. |
| `/season-plans/{id}/tasks/page` | `WorkTaskQueries` | `status`, exact required `talent`, exact participant ID `assignee` on a non-superseded assignment. UUID ascending. The older `/task-search` keeps its array, parameter names, and signed Java UUID ordering, with filters and row limits applied in PostgreSQL. |
| `/season-plans/{id}/incidents/page` | `IncidentQueries` | `severity`, `status`; opened time and UUID descending. |
| `/season-plans/{id}/response-history/page` | `ResponseHistoryQueries` | Exact `incidentId` if supplied; recorded time and operation UUID descending. |
| `/season-plans/{id}/measurements/page` | `MetricHistoryQueries` | Catalog key `metric`, exact evidence `territory`, ISO instant `from` inclusive and `to` exclusive. Observed time and UUID descending. Joined evidence and persisted assessment are absent when not recorded. The read never reclassifies a measurement. |
| `/season-plans/{id}/reports/page` | `ReportHistoryQueries` | Version and status descending. Entries contain report ID, version, title and status. Version, export and legacy full snapshot routes keep their response shapes. |
| `/audit-log` | `AuditQueries` | Existing date/actor/action/season/object page, see §14.11. |

New pages return `{items, hasMore}`. `limit` defaults to 50 (1–100), `offset` defaults to 0 (0–100,000). Owner JDBC adapters bind filter values and fetch at most `limit + 1` rows. `hasMore` does not require a count. Migration 043 adds indexes only; it changes no privileges or business evidence. The material and report pages reuse existing keys. Offset pages are deterministic for unchanged data, not frozen across requests. Old incident/metric rows that lack canonical metadata are not assigned new evidence; affected new reads return 409 with `LEGACY_EXECUTION_METADATA_REQUIRED`.

`GET /season-plans/{id}/dashboard` composes the season summary, local pollen snapshot, critical-incident presence, active incident and overdue task pages, and the most recent stored observation per catalog key (not an aggregate across territories). Active means open or in progress. Overdue means the stored task end is before the snapshot time and the task is neither completed nor cancelled. The two dashboard pages share `limit` (default 20) and have independent `incidentOffset` and `taskOffset`. The critical flag checks all active incidents, not only the returned page. No new risk score, thresholds, state transitions or permissions for commands are inferred from the summary.

`LocalPollenQueries` shows the latest applied reservation receipt for the current material revision, ordered by intent creation time and ID. Its request and confirmation amounts are the receipt amounts in grams, not stock. `recordedConsumptionGrams` is a database sum of locally applied exact-event receipt amounts for the season, not the Tree's cumulative total. Missing receipts return null amounts, not zero. Row timestamps and `asOf` refer to local recorded/snapshot time; the pending flags include unresolved operations from either resource journal, including quarantined consumption. The dashboard never calls the Tree or uses local receipts as funding. Live authority remains with the existing Tree-backed resource queries and commands.

```mermaid
flowchart LR
  HTTP[BoundedReadController] --> Identity[identity: UserReferenceQueries]
  HTTP --> Season[season: SeasonBrowseQueries]
  HTTP --> Work[work: WorkTaskQueries]
  HTTP --> Response[response: IncidentQueries and ResponseHistoryQueries]
  HTTP --> Metrics[monitoring: MetricHistoryQueries]
  HTTP --> Reports[reporting: ReportHistoryQueries]
  Reports --> Season
  HTTP --> Dashboard[workflow: SeasonDashboard]
  Dashboard --> Season
  Dashboard --> Work
  Dashboard --> Response
  Dashboard --> Metrics
  Dashboard --> Local[pollen: LocalPollenQueries]
  AuditHTTP[AuditQueryController] --> Audit[audit: AuditQueries]
  AuditHTTP --> Identity
```

```mermaid
sequenceDiagram
  participant Browser
  participant HTTP as BoundedReadController
  participant ID as UserReferenceQueries
  participant View as SeasonDashboard
  participant Owner as Season / pollen / response / work / monitoring owners
  participant DB as PostgreSQL
  Browser->>HTTP: GET /season-plans/{id}/dashboard (session)
  HTTP->>ID: Confirm active UUID
  HTTP->>View: Read bounded dashboard pages
  Note over View,DB: Bootstrap uses a read-only repeatable-read transaction
  View->>Owner: Get season summary and material revision
  View->>Owner: Read local pollen snapshot and both pending flags
  View->>Owner: Check active critical incident and read current incident page
  View->>Owner: Read overdue tasks and latest observations
  Owner->>DB: Indexed SELECTs only; no provider calls
  View-->>Browser: Detached facts and independent page metadata
```

No React screen, operational deployment, or measured performance claim is part of this query slice.

### 14.13 As-built assembly and use-case index

`com.seasonplan.SeasonPlanApplication` starts one Spring Boot 3.2 application. One Maven build packages the Java 17 JAR; Liquibase migrates one PostgreSQL 14 database. The component/port and sequence views for UC-1 are in §14.9; UC-2 is below; UC-3 is in §§14.5, 14.9 and 14.10; UC-4 is in §§14.6, 14.8 and 14.10; UC-5 is in §14.7. Audit and delivery (§14.11) and read models (§14.12) are shared capabilities, not a second execution path.

| Owner | Current data (PostgreSQL table names or prefixes) | Adapter and composition |
|---|---|---|
| Season | `season_plans`, `season_plan_*`, `readiness_checklist_items`, `season_planning_acceptance`, `season_readiness_evidence`, `season_operational_receipts` | `JdbcSeasonPlanRepository`, `JdbcSeasonBrowseQueries`, `JdbcOperationalSeasonReceipts`; `LifecycleConfiguration`, `OperationalControlConfiguration`, `BoundedReadConfiguration` |
| Pollen | `pollen_operations`, `pollen_reservation_bindings`, `pollen_consumption_operations`, `pollen_demand_receipts`; the original `pollen_reservations` is not live stock | `JdbcPollenIntentRepository`, `JdbcPollenDemandReceipts`, `JdbcLocalPollenQueries`; `LifecycleConfiguration`, `OperationalControlConfiguration`, `PollenTreeIntegrationConfiguration` |
| Work | `magic_tasks`, `fairy_assignments`, `work_participant*`, `work_participation_confirmations`, `work_assignment_replacements`, `work_execution_*`, `task_deadline_*` | Owner JDBC preparation, directory, replacement and execution adapters; `LifecycleConfiguration`, `DeadlineJobsConfiguration`, `BoundedReadConfiguration` |
| Ritual | `ritual_sessions`, `ritual_session_participants`, `ritual_session_events`, `ritual_start_operations` | `JdbcRitualSessionRepository`, `JdbcRitualStartRepository`; `LifecycleConfiguration` |
| Monitoring | `climate_metrics`, `measurement_evidence`, `metric_import_jobs` | `JdbcClimateMetricRepository`, `JdbcMeasurementEvidenceRepository`, `JdbcMetricHistoryQueries`, `JdbcMetricImportJobs`; `LifecycleConfiguration`, `MetricSourceConfiguration`, `BoundedReadConfiguration` |
| Response | `magic_incidents`, `correction_actions`, `response_command_history`, `correction_escalation_*` | Owner JDBC commands, current incident and history queries; `LifecycleConfiguration`, `DeadlineJobsConfiguration`, `BoundedReadConfiguration` |
| Reporting | `season_report_versions`; old `season_reports` is not the version store | `JdbcSeasonReportRepository`, `SnapshotReportExporter`; `ReportingConfiguration`, `BoundedReadConfiguration` |
| Reference | `calendar_validation_evidence`; configured rule/catalog policies | `RestNaturalCalendarClient`, `JdbcCalendarEvidenceRepository`; `ExternalDataConfiguration`, `LifecycleConfiguration` |
| Identity | `users`, `local_credentials`, `user_roles`, Spring JDBC `spring_session*` | Session, credential and directory adapters; `SecurityConfiguration`, `AccountAdministrationConfiguration` |
| Audit | `audit_log_entries` | `JdbcAuditLogRepository`; `AuditConfiguration` |
| Notification | `notification_outbox`, `notification_recipient_resolutions`, `notification_user_deliveries`, `notification_inbox`; legacy delivery history is retained | `JdbcNotificationOutbox`, `JdbcNotificationDeliveryWorker`, `JdbcNotificationDeliveryGateway`, optional `SmtpNotificationEmailGateway`; `NotificationDeliveryConfiguration` |

Owner APIs exchange detached values (IDs, immutable records, copied collections); they do not share mutable aggregates or repositories. Spring HTTP input and scheduler adapters call these contracts. Direct calls include response to `SeasonLifecycle`, monitoring to `MetricReactions`, and producers to `AuditTrail` and `NotificationOutbox`. Workflow adapters bridge the required ports for season funding, readiness, recovery and report sources, approved archived pollen demand evidence, identity recipient resolution and dashboard composition. Bootstrap constructs these adapters; the business package graph is acyclic and has no dependency back to `workflows`. The dashboard's multi-owner transaction is read-only; neither it nor a report makes authoritative pollen decisions from local history. Local report persistence does not make the Tree part of the local transaction. The archived report candidate query filters by season state via a read-only SQL join; task and correction job seeding also joins season status as a candidate filter. Jobs recheck current eligibility through the season API under the command lock before acting. None of these adapters writes season rows. The durable pollen and scheduled phases are specified in §§14.3, 14.8, 14.10 and 14.11.

**UC-2 component and interface view:** `LifecycleController` uses the same authenticated plan routes as UC-1, including review history/readiness and explicit `/verify`, `/approve` and `/return`. The current implementation does not approve directly from SUBMITTED. Missing authoritative confirmation blocks approval without silently returning the plan. The Chief's reasoned return remains available. A qualifying applied resource rejection returns the plan atomically, as shown below. Conditional approval stores requirements that fresh readiness checks against validated evidence (§14.14).

```mermaid
flowchart LR
  Web[LifecycleController and trusted session actor] --> API[season provided: SeasonPlanning]
  API --> Owner[SeasonPlanService and SeasonPlanPolicy]
  Owner --> Funding[season required: ResourceEvidenceSource]
  Pollen --> Return[season provided: ReservationRejection under same write transaction]
  Return --> Owner
  Adapter[PollenResourceEvidenceSource] -. implements .-> Funding
  Adapter --> Pollen[pollen provided: PollenOperations]
  Pollen --> Tree[pollen required: PollenTreeClient]
  Owner --> Calendar[reference provided: NaturalCalendarValidation]
  Owner --> Store[Private season JDBC and CommandTransaction]
  Owner --> Audit[audit provided: AuditTrail]
  Owner --> Notice[notification provided: NotificationOutbox]
```

```mermaid
sequenceDiagram
  actor Chief as Chief Guardian
  participant HTTP as LifecycleController
  participant S as Season owner
  participant F as Resource evidence via pollen API
  participant DB as PostgreSQL
  Chief->>HTTP: inspect plan, review history and readiness
  HTTP->>S: authorized reads
  Chief->>HTTP: explicit verify, then approve or return
  HTTP->>S: business decision + session actor
  S->>DB: lock season and reread material/status
  alt Approve after VERIFIED
    S->>F: validate current-material confirmed funding
    S->>S: recheck planning evidence and conditions
    S->>DB: approved plan, acceptance, audit and planner notice if valid
  else Explicit reasoned return
    S->>DB: DRAFT decision, audit and planner notice
  end
  DB-->>HTTP: atomic local commit, or no successful decision
  Note over S,DB: A live rejection lookup never authorizes a return
  F->>DB: Persist definitive rejection receipt before local application
  F->>S: Apply scoped rejection under season lock
  alt Current bound reservation and review cycle, no other possible funding
    S->>DB: DRAFT + reason + audit and planner notice; commit with local receipt application
  else Stale, not in review, scope indeterminate, or possible funding remains
    S-->>F: No season state change
  end
```

Production needs approved policies, restricted runtime database credentials, a trusted provider configuration and a protected ingress. The Java 17/PostgreSQL test environment is not a Helios deployment rehearsal. Provider proposals, development profiles and test-only approved policy fixtures establish adapter and application behavior only. No measured throughput, restore, availability, independent acceptance or release claim follows from this inventory.


### 14.14 Approval evidence and remediation limits

| Additive authenticated command | Owner behavior |
|---|---|
| `POST /season-plans/{id}/approval-conditions/{key}/evidence` | The condition owner role supplies `materialRevision` and an `evidenceReference`. An approved `ApprovalConditionPolicy` validates the reference and scope. Season appends actor, time, version and audit under the plan lock. The standard checklist cannot satisfy these conditions. |
| `POST /season-plans/{id}/calendar-renewals` | The Chief Keeper supplies `materialRevision`. An approved `CalendarRenewalPolicy` authorizes the action and the replacement. Reference evaluates the exact accepted scope outside the write lock. Season rechecks scope, approval, revision, eligible state, policy and prior receipt, then appends the link and audit without changing approval or material. |
| `POST /season-plans/{id}/ritual-sanctions` | The Chief Keeper supplies `materialRevision` and an `operationId`. Season records the current approval, actor and time. This does not change readiness, start a session, or establish success. A start needs the latest sanction for its approval, which must still be unused, as well as the existing readiness and authority checks. |

Migration 045 adds append-only `season_condition_evidence`, `season_calendar_renewals` and `season_launch_sanctions`, guards their approval scope and extends `ritual_start_operations` with a unique Chief sanction reference. The readiness guard uses the current approved calendar chain and validated condition evidence. Old approval, receipt, report and ritual rows receive no invented provenance. Readiness queries remain observational. These commands do not change the edit token or material revision. Existing HTTP shapes are retained, with optional additive evidence on reports.

A generic Tree mutation `404` is uncertain, not a definitive denial. An unresolved dispatched intent blocks conflicting reservation and consumption activity; retry does not redispatch it. Automatic UC-2 return needs locally applied provider rejection evidence for the latest proven bound reservation, current material and current review cycle in `SUBMITTED`/`VERIFIED`. A distinct applied confirmation for the same revision that may still be authoritative prevents automatic return; it does not authorize approval or readiness. The Tree remains the authority for funding. Local receipt application, return, audit and planner notice are atomic. Delayed or repeated application, a superseded binding or indeterminate order cannot return a later review cycle.

Open limitations: a finished task reminder does not rearm after an edited deadline; unsupported exact consumption lookup can create a pending operation without dispatch; descriptive amendment ordering may not match commit ordering; group task operations in SRS §3.6.1 are not implemented. These are not represented as delivered policy gates. No live calendar, metric, Tree or mail provider capability has been verified.
