# SeasonPlan diagrams

## Local CE bridge and Helios deployment

See [Helios deployment and local CLI](VP-BRIDGE.md) for the combined native project, its reopened previews, and commands for authoring diagrams from XML. The project carries forward the current 23 diagrams and adds a Helios Deployment View. The source projections, previews, migration counts and verification files described below refer to the earlier generated baseline, not to the refactored application or the combined project.

## Original project

Open **[SeasonPlan.vpp](SeasonPlan.vpp)** in **Visual Paradigm Community Edition 18.1**. This is one native, editable project, not imported pictures. The authoring plugin is not needed to view or edit it.

Start with **01-L-packages**. `U`, `L`, and `I` mean Use Case, Logical, and Implementation views.

## Diagram index

| Prefix | Content | Views / details |
| --- | --- | --- |
| 01 | Real system modules | Logical package diagram |
| 02 | UC-4 execution and control classes | U / L / I |
| 03 | UC-1 planning states | U / L / I |
| 03-L-UC5 | UC-5 completion and archive states | Logical |
| 04 | UC-2 plan approval activity | U / L / I; implementation approval-callback detail |
| 05 | UC-3 preparation sequence | U / L / I; readiness-fact collection detail |
| 06 | UC-5 communication / cooperation | U / L / I; report-snapshot source detail |
| 07 | Database | Conceptual ER, complete logical-data ER, complete physical ER |

**23 diagrams total.** No deployment diagram is required by the current task matrix.

[Browse native previews](index.html). PNG and SVG files in [previews](previews/) were exported from the saved project by a **second VP process**. Use SVG or the native editor to zoom into the full class and database models. Community Edition watermarks are retained.

## Scope

- The package diagram uses real modules under `backend/src/main/java/com/seasonplan` and `frontend/src`. Java imports define backend dependencies; the named frontend dependencies describe HTTP contracts. These are not a runtime call-order diagram. `bootstrap` is the real assembly module; its wiring fan-out is omitted from the overview and it is not a workflow participant.
- Logical participants and activity partitions use those same module names. A subsystem participant is classified by a representative **inside a real module**, not by a UML Package.
- No test packages, fake adapters, or framework-class inventories are shown.
- Use-case and logical class projections have **no fields or operations in their native models**. Implementation classifiers retain source-declared fields, constructors, and typed methods. Java-generated record accessors, enum helpers, and synthetic members are implicit.
- The implementation class diagram is limited to UC-4 business entities, four core services, and three important contracts. Other workflows refer to their own source-backed objects and contracts, not to technical JDBC/Spring implementation classes.
- Native UML Model containers separate abstraction levels. They are documentation containers, not additional source packages. Package shapes show only real system modules.
- Entity references are associations, not invented ownership/composition. Canonical metrics belong to a plan; the full database view also retains nullable legacy columns.
- The two complete database models each contain all **27 tables** after migrations 001–018. Composite foreign keys retain their column pairs in **one relationship**. Security/session/evidence tables belong in the full database model but not in the workflow class inventory.
- Exact PostgreSQL type text is stored and displayed through VP's custom column types (`userType`), with the original type also recorded on each column. Some built-in generic type slots remain generic in CE. This deliverable does not claim automatic DDL generation. See [schema-constraints.md](schema-constraints.md) and the SQL migrations for CHECK rules, defaults, indexes, triggers, and privileges.

## Navigation and workflow rules

- The UC-2 implementation `approve` action has a native diagram Reference to **04-I-UC2-approval-detail**. That diagram expands the call; it is not a second approval command.
- The UC-3 implementation sequence has a native `ref` InteractionUse to **05-I-UC3-readiness**.
- `SeasonReportService` has a native diagram Reference to **06-I-UC5-snapshot**. This expands source collection for both generation and approval-time reconstruction.
- UC-2 verification is a separate committed command. Approval reads resource evidence and can automatically return the plan to DRAFT **inside its own transaction**. Manual return is a separate choice. Failed reads or validation do not lead to approval. Failed writes propagate to the transaction owner; only normal callback completion permits COMMIT. Notification delivery is independent of the response.
- UC-3 manual checklist completion and `markRitualReady` are separate commands. The implementation `alt` separates successful writes from the blocked result. `workflows` collects facts; `ritual` evaluates them without repository calls.
- UC-5 generates a versioned DRAFT report, reconstructs and checks its source snapshot during approval, then approves and completes atomically. Export uses an approved snapshot. Archive is a separate command.

## Current-code gaps are not presented as implemented features

- UC-5/SRS permit completion from CORRECTION. The current `ReportPolicy` and `SeasonPlan.complete` accept only ACTIVE for initial completion. The logical state diagram marks the CORRECTION transition **required but not implemented**. The status enum alone does not establish an implemented command.
- Entry into CORRECTION, recovery from EMERGENCY, and cancellation commands are not implemented. No invented transitions were added.
- UC-4/UC-5 REST/UI composition and a persistent implementation of `SeasonReportRepository` are absent. The logical UC-5 frontend initiation is marked as target UI. Report source ports describe required inputs; they do not assert that missing adapters are wired.
- Pollen reservations and consumption are authoritative in the external Pollen Tree. The legacy local `pollen_reservations` table still exists. Migrations 017–018 add operation evidence; they do not drop that table. A local transaction does not make remote resource reads atomic with PostgreSQL.
- No production code was changed to close these gaps.

## Verification

[validation.json](validation.json) records the delivered file's SHA-256 and inspection results. [native-reopened.xml](native-reopened.xml) records the saved native elements.

Checks include coverage, source signatures and operation links, abstraction member policy, model/shape endpoints, saved bounds, routes avoiding unrelated nodes, communication-message placement, composite FK mappings, interaction operands, native navigation, and normal relationship-caption mode.

This is **native model/geometry/export verification**, not full desktop mouse/drag automation or application-runtime certification. No application tests were added or run for diagram-only changes.

## Regeneration

Documentation tooling uses the existing Java compiler, Python, Graphviz, and VP Open API. These are authoring tools, not additions to the application stack. Java source is parsed with `--release 17`; the VP plugin is compiled for VP's Java 11 runtime.

From PowerShell:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\arch_docs\diagrams\tools\Generate-Diagrams.ps1
```

Use a **new `-OutputDirectory`** to preserve manual edits. `-ReplaceGenerated` accepts only a project whose bytes still match its last validation receipt. An optional `-BaselineProject` supplies native project infrastructure; it is copied before use. Otherwise the runner obtains a historical native baseline from Git and creates a new project through the Open API. Temporary plugin installation and scratch files are removed on exit.
