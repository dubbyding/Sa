# /build-doc - Document A Completed Task

## Action

Generate the canonical implementation document for a single completed task in the current build. Hybrid format: ticket header (status + AC pass/fail) on top, technical body (files, decisions, tests, follow-ups) below.

Manual, per-task. Independent of `/build-recap` (which is build-level).

## Required Input

`$ARGUMENTS` is `<feature-slug> <task-id>`.

- `<feature-slug>` — optional. Defaults to `.vibe/builds/.active`.
- `<task-id>` — **required**. Matches a task in `TASKS.md` (e.g. `T1`, `T07`).

If `<task-id>` is missing, stop and ask the user. If the slug cannot be resolved, list known slugs and stop.

## Preconditions

- target build folder `.vibe/builds/<feature-slug>/v<latest>/` exists
- `TASKS.md` lists `<task-id>`
- `tasks/T<id>.status.md` exists and reports `done` (or `escalated` with explicit user override — see Steps step 4)
- the task's commits (if any) are reachable from the current branch or already merged

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Resolve `<task-id>` against `TASKS.md`. Stop if not found.
3. Read inputs (read-only; do not mutate any source file):
   - `USER_STORY.md` — pull acceptance criteria for the ticket the task is bound to
   - `GOAL.md` — pull in-scope / out-of-scope items relevant to this task
   - `PLAN.md` — pull the original plan section for this task (approach, risks, verify commands)
   - `TASKS.md` — task row: id, role, model, ticket, parallel group, files, verify, reviewer, security flag
   - `tasks/T<id>.status.md` — status, attempts, verify result, reviewer verdict, security-review verdict, escalation notes if any
   - `RECAP.md` — only if it has been started; pull any per-task verdict already written
4. **Status gate**:
   - if `tasks/T<id>.status.md` reports `done` → proceed
   - if `escalated` → tell the user: "Task `<id>` is escalated, not done. Generating doc anyway will capture the escalation state. Proceed?" Wait for explicit `yes`.
   - if any other status (`pending`, `blocked`, `in-progress`) → stop and tell the user the task is not complete
5. **Resolve commits for this task**:
   - read the per-task ticket from `TASKS.md` (a task is bound to one ticket — epic or sub-ticket)
   - `git log <base>..HEAD --oneline --grep="<task-ticket>"` per touched repo from `TASKS.md`
   - capture: repo, SHA, subject, file count, +/- lines
   - if no commits found, note "no commits attributable to this task" and continue (doc is still useful for design-only tasks)
6. **Resolve PR link** (if any):
   - if `RECAP.md` has a PR section, pull the PR URL for each repo the task touched
   - else best-effort: `gh pr list --state all --search "<task-ticket> in:title"` per touched repo
7. **Resolve docs output folder**:
   - `.vibe/builds/<feature-slug>/v<latest>/docs/` — create if missing
   - target path: `.vibe/builds/<feature-slug>/v<latest>/docs/T<id>.md`
   - if the file already exists, ask the user: "Overwrite `<path>`, append a new section dated today, or stop?"
8. **Dispatch a sub-agent with `model=haiku`** to compose the document:
   - the sub-agent is read-only on the source files and only writes the target doc
   - hand it the structured context (steps 3–6) — do not let it re-read every file
   - it MUST follow the template in `## Document Template` below verbatim
   - it MUST NOT invent acceptance criteria, files, commits, or PR URLs — only use what was passed in
   - it MUST NOT add AI attribution (`Generated with Claude`, `Co-Authored-By: Claude`, etc.)
   - it MUST keep prose terse and factual — no marketing tone
9. Verify the written file:
   - exists at the target path
   - non-empty
   - contains every required section heading from the template
   - if any header is missing, re-dispatch once with a corrective prompt; after a second failure, escalate to the user
10. **Append a one-line index entry** to `.vibe/builds/<feature-slug>/v<latest>/docs/INDEX.md` (create if missing): `T<id> | <ticket> | <role> | <status> | <doc-path>`.

## Document Template

The haiku sub-agent must produce a file matching this structure exactly. Section order is fixed.

```markdown
# T<id> — <one-line task title>

## Ticket

- **Task ID:** T<id>
- **Ticket:** <TICKET-ID>
- **Role:** <role from TASKS.md>
- **Model:** <model from status file>
- **Attempts:** <count from status file>
- **Status:** <done | escalated>
- **Build:** <feature-slug> v<N> on branch `<branch>`

## Acceptance Criteria — Pass / Fail

| AC | Description | Result | Evidence |
|----|-------------|--------|----------|
| AC1 | <text from USER_STORY.md> | pass / fail / partial | <test name, file path, or verify output ref> |
| AC2 | ... | ... | ... |

Only include ACs from `USER_STORY.md` that are scoped to this task's ticket. Mark `partial` when intent met but follow-up needed; mark `fail` when explicitly deferred or broken.

## What Was Built

2–4 sentences. The actual implemented behavior. No marketing tone.

## Files Touched

Group by repo. Path + one-line purpose per file.

### <repo-name>
- `<relative/path/File.java>` — <one-line purpose>
- `<relative/path/Other.java>` — <one-line purpose>

## Key Implementation Decisions

Bulleted list. Each item: **<decision>** — short rationale. Cover hashing, indexing, retry policy, contract shape, etc., when relevant.

## Deviation From PLAN.md

State explicitly if the implementation diverged from the plan and why. Write `None` if it matched.

## Test Coverage

- **Unit:** <what is covered, file paths>
- **Integration:** <what is covered, file paths>
- **Manual / verify command:** <command from TASKS.md and pass/fail>
- **Gaps:** <explicit deferrals>

## Reviewer Verdict

One-paragraph summary of the reviewer's findings from `tasks/T<id>.status.md`. If a security review ran, include its verdict on a separate sub-bullet.

## Risks & Follow-ups

Bulleted list. Each item: short risk or follow-up task with severity (low / medium / high) and suggested owner if known.

## Commits

| Repo | SHA | Subject |
|------|-----|---------|
| <repo> | `<sha>` | `<subject>` |

Or `None — design-only task` if no commits were attributable.

## Related PR(s)

- <repo>: <PR URL>

Or `None` if no PR is linked yet.

## References

- USER_STORY: `.vibe/builds/<slug>/v<N>/USER_STORY.md`
- PLAN: `.vibe/builds/<slug>/v<N>/PLAN.md`
- Status: `.vibe/builds/<slug>/v<N>/tasks/T<id>.status.md`
```

## Forbidden Content

- AI attribution of any kind (`Generated with Claude`, `Co-Authored-By: Claude`, `🤖`, etc.)
- invented acceptance criteria, files, commits, or PR URLs
- speculative future work presented as completed work
- copying entire diff bodies — reference paths only

## Human Gate (Required At End)

When the doc is written, **stop and tell the user**:

> Implementation doc written at `<path>`. AC pass/fail: `<N>/<M>`. Reviewer verdict: `<approved | findings | escalated>`. Open follow-ups: `<count>`. Review the doc and either: (a) approve, (b) request edits, (c) re-run for another task.

Do not auto-run any next command.

## Output

Return:

- task id
- ticket
- doc path
- AC pass/fail counts
- reviewer verdict surfaced from status file
- commit count and PR URL(s) if any
- whether the doc was newly created, appended to, or overwritten
- INDEX.md entry added

