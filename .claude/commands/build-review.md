# /build-review - Final Review Of The Build

## Action

Run a build-level review across all completed tasks using `.claude/agents/rules/review-routing-rules.md`. This is separate from the per-task review inside `/build-execute` and focuses on cross-cutting concerns (cross-layer integration, contracts, rollout). Gates `/build-commit`.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional, defaults to the latest active build).

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. **Refresh code intelligence first**:
   - run `npx gitnexus analyze` so reviewer's `detect_changes` and `impact` see the new code
   - report failure but do not block review
3. Read:
   - `USER_STORY.md`, `GOAL.md`, `PLAN.md`, `TASKS.md`, `RECAP.md`
   - `.claude/agents/rules/review-routing-rules.md`
   - `.claude/agents/roles/reviewer.md`
4. Confirm all per-task status files under `tasks/T<id>.status.md` are `done` or `escalated` with explicit acceptance. Stop and ask the user if any task is still `in_progress`, `pending`, or `blocked`.
5. **Diff-size sanity check** — compare actual change set against the plan:
   - run `git diff --stat <base>...HEAD` (base from `PLAN.md` branching strategy, default `main`)
   - aggregate `affected_files` from `TASKS.md` into the planned file set
   - compute changed-file count and lines changed
   - if changed files exceed planned files by more than **50%** OR lines changed exceed **2000**, flag this as a runaway and surface it to the user before invoking the reviewer:

     > Diff size sanity check: planned X files, actual Y files (+Z%). Lines changed: L. This exceeds the threshold. Continue review or `/build-replan`?

   - the reviewer still runs after, but the user has the context to decide
6. Choose the reviewer path per `review-routing-rules.md`:
   - prefer a different harness (Codex first, then Gemini CLI)
   - if no second harness is available, dispatch a sub-agent with `model=opus` as `reviewer`
   - pick the reviewer with the strongest fit for the changed area (Kotlin/Android UI, BLE, persistence, etc.)
   - for auth, security, crypto, BLE pairing/bonding, persistence migrations, or cross-layer changes, always pick the strongest available alternative harness before falling back
7. The reviewer focuses on **cross-cutting concerns** (per-task review already happened in execute):
   - end-to-end correctness against `USER_STORY.md` acceptance criteria
   - project guards (`.vibe/GUARDS.md`, root and local `AGENTS.md`)
   - language standards under `.claude/standards/languages/`
   - framework standards under `.claude/standards/frameworks/`
   - integration risk across changed layers/packages
   - missing integration / contract tests
   - rollout, migration, and contract risk
   - when GitNexus is available, run `gitnexus_detect_changes` on the change set and `gitnexus_impact` on shared symbols
8. Reviewer appends a build-level report to `RECAP.md`:
   - `Findings` (ordered by severity)
   - `Test Gaps`
   - `Rollout or Contract Risks`
   - `Open Questions or Assumptions`
   - `Approval or Escalation Recommendation`
9. If unresolved blocking findings remain, surface them to the user. `/build-commit` must not proceed until they are resolved or explicitly accepted.

## Review Scope Bias

Bias toward deeper review when the change touches:

- auth and permissions
- security, crypto, keystore, credentials, secrets
- BLE pairing, bonding, channel, routing, protocol, serialization
- persistence migrations and data backfills
- background/foreground service lifecycle
- cross-layer contracts

## Human Gate (Required At End)

When the reviewer returns, **stop and ask the user**:

> Build-level review complete. Verdict: <approved | findings | escalation>. Blockers: <list or none>. Do you want to proceed to `/build-commit`, address findings, or stop?

Do not auto-run `/build-commit`. Wait for explicit user approval.

## Output

Return:

- gitnexus refresh status
- reviewer path used
- approval signal or escalation
- blockers if any
- **next command to run (after user approval):** `/build-commit <feature-slug>`

