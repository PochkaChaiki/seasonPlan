# Helios deployment and local Visual Paradigm CLI

Open [SeasonPlan-with-deployment.vpp](helios/SeasonPlan-with-deployment.vpp) in Visual Paradigm CE 18.1. It is an editable native project; the plugin is only for authoring. `08-D-helios · Развёртывание SeasonPlan` is the new Deployment View. See the [reopened SVG](helios/focus.svg), [PNG](helios/focus.png), [inventory](helios/inventory.xml), [bridge receipt](helios/receipt.json), and [read-only preservation comparison](helios/preservation.json).

The input was the current manual `SeasonPlan.vpp`, not a regeneration. The 23 carried views include the matrix's other cells, three ER diagrams and the existing detail diagrams. A read-only comparison found all original diagram, shape and model IDs. The native save reordered element references and changed 11 connector pin offsets in `02-L-UC4-classes`. Its reopened Open API attributes and PNG match the original; raw SVG bytes differ. Two native relationship registries retained existing entries and added new references.

This work does not update source mappings, previews, schema notes or historical validation for the carried views. A separate Generate smoke test reopened all 23 diagrams from the historical `model.xml`. The source-to-XML pipeline (`JavaSourceInventory` → `Build-Model.py`) fails on the refactored checkout at `('SeasonPlanService','createDraft',None,2)`. The older XML ER views end at migration 018; the current changelog extends through 045.

## Run the bridge locally

Use Windows PowerShell 5.1, a JDK with `javac --release 11`, and local CE 18.1 (default `X:\apps\Visual Paradigm CE 18.1`; override with `-VisualParadigm`). The app uses Java 17; the plugin runs in CE's bundled Java 11. Use a saved project and a **new output directory** under an existing writable parent. Run the following in PowerShell from the repository root:

```powershell
$bridge = '.\arch_docs\diagrams\tools\Invoke-VpBridge.ps1'
$baseline = '.\arch_docs\diagrams\SeasonPlan.vpp'
$work = Join-Path $env:TEMP ('seasonplan-vp-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null

# Inventory: native diagram ID, name, type, and element count.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File $bridge -Operation Inspect `
    -InputProject $baseline -OutputDirectory "$work\inventory"

# Generate a NEW project from a copy of the historical authoring XML.
Copy-Item .\arch_docs\diagrams\model.xml "$work\author.xml"
# Edit author.xml before running this command.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File $bridge -Operation Generate `
    -InputProject $baseline -Spec "$work\author.xml" -OutputDirectory "$work\generated"

# Append one deployment diagram to a copy of the manual project.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File $bridge -Operation AppendDeployment `
    -InputProject $baseline -Spec .\arch_docs\diagrams\helios-deployment.xml `
    -OutputDirectory "$work\with-deployment"
```

- **Generate** accepts the `<project>` format in [model.xml](model.xml). Edit diagram names, shapes, routes and notes; keep cross-referenced IDs consistent. Use unique diagram IDs of letters, digits, `_`, or `-`, starting with a letter or digit. Existing families: class, package, state, activity, sequence, communication and ER. `-InputProject` seeds VP infrastructure; its diagram content is **not** carried forward. The new project is `SeasonPlan.vpp` in the output directory.
- **Inspect** publishes `inventory.xml` and `receipt.json`, not a project. Optional `-FocusDiagram '<exact native name>'` adds that diagram's native shape/connector details plus `focus.svg` and `focus.png`; use the inventory name, not a file name or abbreviation.
- **AppendDeployment** accepts the `<deployment>` format in [helios-deployment.xml](helios-deployment.xml). Specify Node, Artifact, DeploymentSpecification and NOTE elements with fixed bounds. Define parent Nodes before children. Define communication paths between Nodes using orthogonal points on their perimeters and a caption rectangle. The command refuses an input with a deployment diagram. It publishes `SeasonPlan-with-deployment.vpp`, both inventories, the focused exports and a receipt.

The CLI uses temporary project copies and a temporary local plugin, not a server. It blocks XML DTDs and external entity/schema resolution. It stages outputs, checks the input and XML hashes, and publishes only to a new directory. For Generate and AppendDeployment, it checks a scratch copy of the candidate in a second CE process before publication. Append checks the [base inventory](helios/baseline-inventory.xml) (native ID/name/type/element count), not every native definition. VP may normalize native records on save; see the independent read-only comparison for this delivery. Do not edit the `.vpp` database directly.

## Deployment assumptions and verification limits

- Source: `ARCH.md` §§2–3, 11 and 14; Helios infrastructure in the SRS; current `application.yml`, `application-prod.yml`, frontend proxy, and backend security/provider settings.
- Target: one native Java 17 process on FreeBSD 14.4-STABLE amd64. No Linux containers or Vite/Node runtime on Helios. A protected TLS ingress on Helios is the selected assumption because the checked-in production profile listens on `127.0.0.1`. The ingress strips `/api` and forwards to root-relative endpoints. Same-origin static packaging and ingress/certificate wiring still need implementation or verification.
- JDBC defaults to localhost; PostgreSQL 14 physical placement, TLS provisioning, quotas, service accounts, and backup/restore remain open. Database credentials are external, with separate runtime and Liquibase identities. The management port is loopback-only by default and security denies actuator URLs.
- Provider Nodes represent required or conditional integrations, not installed services. Live providers and policies need approval. The diagram does not claim replicas, failover, backups, load results or Helios rollout.

Run the CE integration test from the repository root:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\arch_docs\diagrams\tools\Test-Invoke-VpBridge.ps1
```

This test exercises the public CLI with a small XML project, unsafe/invalid XML, names with spaces and apostrophes in working paths, existing output, native reopen/export, and append/duplicate refusal. The deployment delivery checks editable model types, nesting, Deployment and Association endpoints, saved bounds, routes and captions in CE. These are native model and export checks, not full desktop mouse/drag tests or live deployment tests. No application tests are part of this diagram delivery.
