# /build-recap - Finalize Recap For Reference In Future Versions

## Action

Close out the build. Refresh code intelligence, write the canonical `RECAP.md`, and update `.claude/context/` so a future `v<N+1>` of the same feature (or any other build) can use this as ground truth.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional, defaults to the latest active build).

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Confirm prior phases ran:
   - every `tasks/T<id>.status.md` is `done` or `escalated` with notes
   - `/build-review` produced a verdict in `RECAP.md`
   - `/build-commit` landed at least one commit
   - `/build-pr` opened a PR (optional — recap still allowed without a PR)
3. **CI status gate** (only if a PR exists):
   - run `gh pr checks <PR-number>` for the build's PR
   - if any check is `failing` or `pending`, **stop** and ask the user:

     > CI checks for PR `<url>` are not green (failing: X, pending: Y). Recap should not finalize as `shipped` until green. Options: (a) wait and re-run `/build-recap`, (b) mark this recap `draft-pr`, (c) explicitly accept and proceed.

   - record the CI verdict in `RECAP.md` regardless of choice
4. **Refresh code intelligence**:
   - run `npx gitnexus analyze` to capture the post-implementation graph
   - report failure but do not block recap
5. Read:
   - `USER_STORY.md`, `GOAL.md`, `PLAN.md`, `TASKS.md`
   - the per-task and build-level reviewer verdicts already appended to `RECAP.md`
   - the commit log for this branch (`git log <base>..HEAD --oneline`)
6. Write the final `RECAP.md` for the build with these sections, replacing prior placeholder content but **preserving the per-task and build-level reviewer verdicts**:
   - `Summary` — one paragraph: what shipped and why
   - `Branch & Commits` — branch name, list of commit subjects with SHAs
   - `Tasks Shipped` — id, outcome, files, verify result, attempts (from status files)
   - `Reviewer Verdicts` — per-task and build-level findings
   - `Security Review` — verdicts from any tasks that triggered `security-review`
   - `CI Status` — green / failing / pending at recap time, with PR check link
   - `Test Coverage` — what was tested, what was deferred
   - `Residual Risk` — known issues, follow-ups
   - `Rollout Notes` — deploy order, feature flags, migration steps if any
   - `Lessons For v<N+1>` — what would change next time
   - `PR Link` — if `/build-pr` ran
   - `Token Cost (Approximate)` — tally from status files: per task model + attempts; rough total in tokens or sub-agent calls. Best-effort; mark `unknown` if instrumentation absent.
7. **Update `.claude/context/builds/<feature-slug>.md`** with the same summary fields, plus:
   - `Status` — `shipped`, `draft-pr`, or `escalated`
   - `Versions` — list of all `v<N>` folders for this slug
   - `Latest Version` — the version this recap is for
   - `Affected Layers / Packages` — pulled from `TASKS.md`
   - link back to `.vibe/builds/<feature-slug>/v<latest>/RECAP.md`
8. If `.claude/context/builds/<feature-slug>.md` already exists from `/build-init`, append the recap section rather than replacing the init metadata.
9. Append a one-line entry to `.claude/context/builds/INDEX.md` (create if missing) with: slug, version, status, date, branch, PR URL — so all builds are discoverable.
10. Clear `.vibe/builds/.active` so the user explicitly chooses the next build (or `/build-switch`).

## What This File Is For

`v<N+1>` of the same feature must read this file before planning. `/build-plan` already pulls `v<N-1>/RECAP.md`; this command guarantees the file is meaningful.

Other future builds touching the same layers/packages can grep `.claude/context/builds/INDEX.md` to find related prior work.

## Human Gate (Required At End)

When recap is written, **stop and tell the user**:

> Recap finalized at `.vibe/builds/<feature-slug>/v<latest>/RECAP.md` and context updated at `.claude/context/builds/<feature-slug>.md`. Build is closed. To start a follow-up, run `/build-init <same-or-new-slug> ...`.

## Output

Return:

- recap path
- context path
- gitnexus refresh status
- status (`shipped` | `draft-pr` | `escalated`)
- versions tracked under this slug
- PR URL if any

