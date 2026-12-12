# Write clear documentation

Start with what the reader needs to do, find, understand, or decide. Put the information in the order the reader needs it. Use headings that name the task or subject.

## Choose a structure for the reader's purpose

- **Procedure or runbook:** State when to use it and what must be ready. Number actions that must happen in order. Put each condition before the action it controls. For each check, say where to look and what to compare. Name the rule used to judge the result and give its version if relevant. Say what to record or decide and what to do if the result differs from the expected result.
- **Tutorial:** State what the reader will learn and what they need to start. Lead them through a working example with checkpoints that show progress.
- **Reference or specification:** Group entries by what readers look up, such as API operations, fields, or requirement IDs. Keep types, units, limits, and conditions next to the entries they describe. State the required behavior in terms the reader can check.
- **Explanation or architecture:** State the idea or scope first. Explain how the parts relate, where the boundaries are, and why those relationships matter.
- **Decision record:** State the decision and the problem it addresses. Explain the options considered, why the chosen option fits, and what consequences remain.
- **Report:** Lead with the finding or current status. Give the scope, evidence, and limits of the finding. Separate observations from conclusions and proposed actions.

## Make each sentence clear and keep its meaning

Use direct verbs and precise nouns. Name the actor when the reader could confuse who acts. Put conditions and exceptions next to the action or claim they qualify. Separate branches when they lead to different actions or results.

For checks and conclusions, name the observable evidence, where to find it, and the criterion it supports. Distinguish the expected result from what was observed. Say which observations count toward the decision and which are only for diagnosis. State what the evidence leaves open.

When editing wording, preserve requirements, limits, units, IDs, and the strength of obligations. Keep existing table rows and columns; edit within cells. Follow the applicable template. Use the source to resolve unclear wording. If the source leaves a gap, flag it without adding facts.

## Examples

These examples show wording changes only.

- **Architecture. Before:** The frontend's access to persistent data is through the backend API. **After:** The frontend accesses persistent data through the backend API.
- **Procedure. Before:** After the form is saved, a comparison of the request status with the expected status on the check sheet is required, with the result recorded in the log. **After:** After the form is saved, compare the request status with the expected status on the check sheet. Record the result in the log.
- **Testing. Before:** Comparison with the 3-second limit applies only to qualifying attempts; the maximum time across all attempts is used only for diagnosis. **After:** Compare times with the 3-second limit only for qualifying attempts. Use the maximum time across all attempts only for diagnosis.

See the [team test plan](../../../../arch_docs/TestPlan.md), §§ 5.2.2, 5.2.5, and 5.2.6, for examples of stating prerequisites, identifying observations, and tying evidence to criteria. These sections illustrate writing techniques. They do not set requirements or prescribe layouts for other documents.

## Review check

- Can readers follow a procedure or tutorial in order and recognize the expected result or next action?
- Can readers find the applicable rule, limit, or exception in a reference or specification?
- Can readers follow the relationships in an explanation, the rationale for a decision, or the evidence for a report's conclusion?
- Do the sources support the claims? Are requirements, limits, IDs, table structure, and links intact where applicable?
