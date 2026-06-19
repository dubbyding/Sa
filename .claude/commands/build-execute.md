# /build-execute - Execute The Plan

## Action

Run tasks from `TASKS.md`. Dispatch each task to a sub-agent at the model tier the architect assigned, respecting the parallel cap. Each sub-agent writes its own status file (no shared-file race). After each task, run the stack's build+test, then dispatch a reviewer per `.claude/agents/rules/review-routing-rules.md`. High-risk areas additionally trigger the `security-review` skill.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional, defaults to the latest active build).

## Preconditions

- `/build-plan` approved `TASKS.md` and `PLAN.md`
- working branch is not in the forbidden list (`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`) — stop if it is

## Per-Task Status Files

To avoid concurrent-edit races on `TASKS.md`, each task writes to its own file:

```
.vibe/builds/<slug>/v<N>/tasks/T<id>.status.md
```

`TASKS.md` is the **plan** (read-only after `/build-plan`). The status file is the **state** (sub-agent owns its own file, no race).

Each status file contains:

```
task_id: T1
status: pending | in_progress | done | blocked | escalated
attempts: 0
verify: pending | pass | fail
reviewer_verdict: pending | approved | findings | escalation
security_review: not-required | pending | pass | findings
notes: <free text from the sub-agent>
```

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Read:
   - `USER_STORY.md`, `GOAL.md`, `PLAN.md`, `TASKS.md`
   - `AGENTS.md` and nearest local `AGENTS.md`
   - `.vibe/GUARDS.md`
   - `.claude/agents/rules/routing-rules.md`
   - `.claude/agents/rules/review-routing-rules.md`
   - `.claude/agents/roles/reviewer.md`
   - `.claude/standards/languages/git.md`
3. Verify the current branch is not forbidden. Stop if it is.
4. Create `.vibe/builds/<slug>/v<N>/tasks/` if missing. For each task in `TASKS.md` with no status file, create `T<id>.status.md` with `status: pending, attempts: 0, verify: pending, reviewer_verdict: pending, security_review: <required-or-not>`.
5. Build execution waves from `TASKS.md`:
   - group by `parallel_group`
   - within each group, respect `depends_on`
   - cap concurrent dispatches at the `Execution Cap` from `PLAN.md` (default `4`)
   - waves run sequentially; tasks inside one wave run concurrently up to the cap
6. **Resume rule**: skip any task whose status file already shows `status: done`. For `in_progress` or `blocked`, ask the user before re-dispatching.
7. For each task in the current wave, dispatch a sub-agent with the task's `model` and `role`. **Standard dispatch prompt context bundle** (every sub-agent receives):
   - the task entry from `TASKS.md` (id, outcome, affected_files, affected_stack, acceptance_checks, rollback_notes, verify_commands)
   - path to the task's status file with explicit instruction: "before any work, set `status: in_progress` and bump `attempts`; on finish, set `status: done` or `blocked` with notes"
   - paths to read: `AGENTS.md`, nearest local `AGENTS.md`, `.vibe/GUARDS.md`, applicable `.claude/standards/` files, `.claude/standards/languages/git.md`
   - the matching stack-role file under `.claude/agents/roles/combinations/` for the `affected_stack`
   - summary of completed prior tasks (id + outcome from their status files) so dependent tasks see what shipped
   - hard rule: do not commit, do not push; commits happen in `/build-commit`
   - dispatch parallel tasks in a **single message with multiple Agent calls** (within cap)
8. **Per-task verification** (orchestrator runs after the sub-agent returns):
   - for each `{cwd, cmd}` pair in `verify_commands`: `cd <repo-root>/<cwd> && <cmd>`
   - record `verify: pass` or `verify: fail` in the status file with the relevant tail of output
9. **Retry budget**: if `verify: fail`, re-dispatch the sub-agent with the failure output appended to the prompt. Max **3 attempts** per task. After 3 attempts:
   - escalate tier per `routing-rules.md` (`junior → mid → lead → architect`) and reset attempts to 1 at the new tier
   - if already at `lead-engineer` and still failing, stop the wave, mark `status: escalated`, surface to the user
10. **Per-task reviewer** (only after `verify: pass`):
    - choose reviewer per `.claude/agents/rules/review-routing-rules.md`
    - reviewer receives: the task entry from `TASKS.md`, the status file, `git diff <base>...HEAD -- <affected_files>`, applicable standards
    - reviewer output must include: `Findings`, `Test Gaps`, `Rollout or Contract Risks`, `Open Questions or Assumptions`, `Approval or Escalation Recommendation`
    - record verdict in the status file
11. **Mandatory security-review trigger**: if `affected_files` match high-risk patterns, additionally invoke the `security-review` skill and record `security_review` verdict in the status file. Trigger patterns (case-insensitive substring match in path or file content topic):
    - `auth`, `authentication`, `oauth`, `jwt`, `token`, `password`, `permission`, `role`, `session`
    - `payment`, `payout`, `refund`, `balance`, `transaction`, `wallet`, `kyc`, `kyb`
    - `migration`, `flyway`, `liquibase`, `schema`, schema files under `resources/db/`
    - `queue`, `kafka`, `sqs`, `pubsub`, `scheduler`, `cron`, `quartz`
    - `webhook`, `callback`
    - `secret`, `credential`, `keystore`, `cert`
    - `MongoConfig`, security config files, `*Filter.java`, `*Interceptor.java`
12. If the reviewer or security-review flags blocking findings, re-dispatch the sub-agent to address them (retry budget still applies). Move `status` to `done` only when verify, reviewer, and security-review (if required) all pass or findings are explicitly accepted.
13. **Human gate after each wave**:
    - when all tasks in a wave reach `done` or `escalated`, stop and ask the user:

    > Wave X complete. Tasks: T1 (done, verify: pass, review: approved, security: <result>), T2 (...).
    > Optional per-task docs: `/build-doc <slug> T1`, `/build-doc <slug> T2`, ... — haiku sub-agent writes the implementation doc for each completed task.
    > Continue to wave X+1, or pause?

    Do not auto-proceed without approval. Per-task docs are never auto-generated; the user runs `/build-doc` explicitly when they want them.
14. When all waves finish, append a build summary to `RECAP.md` with: shipped tasks, residual risk, follow-ups, reviewer verdicts, security-review verdicts.

## Execution Rules

- task-specific constraints first
- preserve service boundaries
- preserve rollout ordering for cross-service tasks
- never mark `RECAP.md` complete until per-task reviews are resolved or explicitly accepted
- never commit code in this command — commits happen in `/build-commit`
- escalate upward on surprises (more files, more services, higher contract impact, higher security risk, higher ambiguity)

## Output

Return:

- per-task results: status, attempts, verify, reviewer verdict, security-review verdict
- wave summary
- escalations
- residual risks and follow-ups
- **next command to run (after user approval):** `/build-review <feature-slug>`

