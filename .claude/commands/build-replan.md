# /build-replan - Re-Engage Architect Mid-Execute

## Action

The plan turned out wrong. Call the architect (opus) to revise `PLAN.md` and `TASKS.md` without bumping the version folder. Snapshots the prior revision so history is preserved.

## When To Use

- a task discovered the affected files were larger than planned
- a parallel group has a conflict the architect missed
- a dependency between tasks was misordered
- a high-risk path needs a new task that didn't exist

Don't use for cosmetic plan tweaks — edit `PLAN.md` directly. Use this when the plan's structure needs the architect.

## Required Input

`$ARGUMENTS` is `<feature-slug> reason: <text>` (slug defaults to `.vibe/builds/.active`, reason is required).

## Steps

1. Resolve target build folder.
2. Determine the next revision number `R`:
   - look for existing `PLAN.v<N>.r*.md` files
   - if none → `R = 1`
   - else → `R = max(r) + 1`
3. **Snapshot** the existing plan and tasks before any change:
   - copy `PLAN.md` → `PLAN.v<N>.r<R>.md`
   - copy `TASKS.md` → `TASKS.v<N>.r<R>.md`
4. Read every `tasks/T<id>.status.md` in the latest version. Categorize tasks as `done`, `in_progress`, `pending`, `blocked`, `escalated`.
5. Dispatch a sub-agent with `model=opus` acting as `architect`:
   - role file: `.claude/agents/roles/architect.md`
   - read: original `PLAN.md`, `TASKS.md`, all status files, the new `reason`, `.vibe/GUARDS.md`, root + local `AGENTS.md`, `.claude/agents/rules/routing-rules.md`
   - **reassess cross-project blast radius** for the revised/new scope using the Cross-Project Blast Radius procedure in `/build-plan` (`.claude/commands/build-plan.md`): group `query` (`@workspace`) to discover which repos the change now reaches, per-repo `impact` on each changed/shared symbol **in its own repo**, and read-code confirmation of every REST/Kafka cross-service seam (the group cross-repo `impact` bridge is unreliable in this build — hint only, never authoritative). When the replan pulls in a new repo/service (as a frontend or downstream consumer), GitNexus-ground its file paths and blast radius the same way before writing its tasks. Refresh the per-repo Risk / Impact table in `PLAN.md`, flag new HIGH/CRITICAL rows.
   - rule: **`done` tasks stay frozen** — never rewrite a shipped task. Revise only `pending`, `in_progress`, `blocked`, `escalated`.
   - re-emit `PLAN.md` and `TASKS.md` with:
     - revised tasks (status reset to `pending` where needed)
     - frozen `done` tasks unchanged
     - new tasks if needed, given fresh ids (continuing the `T<N>` numbering — never reuse old ids)
     - updated parallel groups respecting the same disjoint-files rule
     - updated parallel cap if relevant (re-ask user if max > current cap)
6. Append a `## Replan R<R>` section to `RECAP.md` containing:
   - timestamp
   - reason
   - frozen task ids
   - revised task ids
   - new task ids
   - rationale summary

## Human Gate

When the architect returns, **stop and ask the user**:

> Replan R<R> ready for `<slug>/v<N>`. Frozen: T1, T2. Revised: T3. New: T7. Please review `PLAN.md` and `TASKS.md` against the snapshots `PLAN.v<N>.r<R>.md` / `TASKS.v<N>.r<R>.md`. Approve to resume `/build-execute`, or revise?

Do not auto-run `/build-execute`. Wait for explicit user approval.

## Forbidden

- never bump the version folder (`v<N> → v<N+1>`); that requires `/build-init`
- never rewrite or delete `tasks/T<id>.status.md` for tasks that were `done`
- never re-use a task id that was previously `done`

## Output

- revision number `R`
- frozen, revised, new task ids
- snapshot paths
- next command to run (after user approval): `/build-execute <feature-slug>`

