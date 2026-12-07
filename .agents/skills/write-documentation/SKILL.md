---
name: write-documentation
description: Draft, revise, or review seasonPlan architecture and project documentation, including checks against document templates.
---

# Write seasonPlan documentation

## Scope and sources

- Follow the explicit task scope. Read `AGENTS.md`, applicable business rules, source documents, and all supplied templates in the current worktree. Preserve existing edits.
- Compare each numbered section with the template. Check required content and table fields even when the heading is present. Treat recommended formatting as optional unless the task makes it mandatory.
- Work on documentation only. Include related diagrams only when explicitly requested. Independently verify concrete claims against their sources before the final summary. Do not claim test execution.
- Use the shared [documentation style reference](references/style.md). Both agent profiles must read it before working.

## Write and review

- The parent owns task routing and the write–review cycle. Use the exact custom runtime names `doc-writer` and `doc-reviewer`. Use their configured model, thinking, context, and tool settings without overrides.
- For a review-only task, launch `doc-reviewer` without a writer and leave files unchanged. Give it the original brief, relevant sources and templates, and all complete draft paths or complete in-memory drafts to assess.
- For architectural documentation, the parent must first use `scout` with its configured defaults to gather facts, including for review-only tasks. Require source references in its reply, disable file output, and prohibit edits. For other documentation, gather facts as needed. The writer may use bounded fact-gathering help only as permitted by its profile, the task, and the runtime. Fact gathering does not authorize other document writers or reviewers.
- Authorize document paths explicitly. Only `doc-writer` edits those paths, subject to the publication rule below. Do not expand the edit scope. Give the writer the original brief, relevant sources and templates, and the authorized paths.
- After each writing pass, launch an independent, fresh `doc-reviewer` in read-only mode. Pass the original brief, relevant sources and templates, and all complete draft paths or complete in-memory drafts. Have it assess the complete drafts for prose, traceability, template compliance, links, and methods.
- Check findings against the current sources. Pass required findings and the relevant source context to `doc-writer` for each revision. Each writer invocation performs one writing or revision pass; each reviewer invocation performs one review pass. Neither agent manages the cycle.
- Stop early on approval. Allow at most three complete write–review rounds, including the initial draft and review. Do not start a fourth round. At the cap, stop and report unresolved required corrections and blockers. Keep an unapproved result marked as a draft. In all cases, state whether the result is a draft or ready.
- If the user requests multiple versions and limits `doc-writer` to one path, have it provide any additional complete draft without writing another file. Have `doc-reviewer` assess all complete drafts. The parent publishes only the reviewed text and uses only authorized paths. Use multiple versions only when requested.
