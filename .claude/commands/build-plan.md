# /build-plan - Architect Plans The Current Build

## Action

Dispatch the `architect` role as an Opus sub-agent. Architect reads the requirement, inspects the code, and produces `PLAN.md` and `TASKS.md` with difficulty, role tier, model tier, branching strategy, parallel/series grouping, file-disjoint check, and parallel-cap negotiation.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional). If omitted, use the most recently modified slug under `.vibe/builds/`.

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`. If none, stop and tell the user to run `/build-init` first.
2. Confirm `USER_STORY.md` and `GOAL.md` exist and are populated.
3. If `v<N-1>` exists for the same slug, read `v<N-1>/RECAP.md` and `v<N-1>/PLAN.md` to learn what failed or shipped before.
4. Dispatch a sub-agent with `model=opus` acting as `architect`:
   - role file: `.claude/agents/roles/architect.md`
   - read `AGENTS.md`, `.vibe/GUARDS.md`
   - read this build's `USER_STORY.md` and `GOAL.md`
   - read prior version's `RECAP.md` if it exists
   - read `.claude/agents/rules/routing-rules.md`
   - use GitNexus (`query`, `context`, `impact`) to map affected code paths and blast radius before planning
   - run the **Blast Radius** procedure (see section below) to assess impact across layers/packages within this app
5. The architect writes `PLAN.md` with:
   - implementation approach
   - major phases
   - layer/package ownership
   - **branching and commit strategy**: confirm working branch name (already set by `/build-init`), commit cadence (per task vs per wave), forbidden branches
   - validation strategy (per-task Gradle build+test commands)
   - review path
   - rollout ordering
   - contract notes
   - tradeoffs and rejected alternatives
6. The architect writes `TASKS.md` — one entry per task containing:
   - `id` (`T1`, `T2`, ...)
   - `status` (initial: `pending`)
   - `difficulty`: `easy` | `medium` | `hard`
   - `role`: `junior-implementer` | `mid-implementer` | `lead-engineer`
   - `model`: `haiku` | `sonnet` | `opus`
   - `parallel_group` (tasks sharing a group id may run concurrently)
   - `depends_on` (list of task ids)
   - `outcome`
   - `affected_files` (explicit file globs/paths — used for conflict check)
   - `verify_commands` (list of `{cwd, cmd}` pairs — see Verification Mapping; `cwd` is the repo root `.`)
   - `risk`
   - `acceptance_checks`
   - `rollback_notes`
   - `reviewer_path`

## Blast Radius (Single Repo, Across Layers/Packages)

Before finalizing tasks, the architect MUST assess blast radius across **every layer and package the change touches** within this app, not only the entry point. This is one repo, so blast radius is internal: a change in one package (e.g. `ble`) can ripple into `routing`, `security`, `persistence`, or a background service.

Procedure:

1. **Discover what the change reaches.** Use GitNexus `query`/`context` on this repo to find the symbols, packages, and files involved in the concept.
2. **`impact` on each shared/changed symbol.** For every symbol you plan to modify: `impact({target: "<symbol>", direction: "upstream"})`. Single-repo `impact` is the reliable blast-radius tool. Report direct callers, affected flows, and risk.
3. **Trace internal seams by reading code.** For each cross-layer boundary (e.g. service ↔ repository, BLE callback ↔ routing, serializer ↔ protocol handler), confirm the downstream consumer from code, then run `impact` on the consumer-side symbol.
4. **Record an impact table** in `PLAN.md` (Risk / Impact section): one row per `(symbol, package/layer)` with direct/upstream counts, affected flows, and risk level. Flag every HIGH/CRITICAL explicitly and call it out at the Human Gate.

Coverage caveat: the GitNexus index can be stale. If it is behind HEAD, say so in `PLAN.md` and verify the seam from code rather than trusting the graph.

## Parallel Conflict Rule

Tasks sharing a `parallel_group` **must have disjoint `affected_files`**. Architect enforces this. If two tasks must touch the same file, they cannot be in the same group — split into series via `depends_on`.

## Parallel Cap Negotiation

After the architect drafts groups, count the largest `parallel_group` size.

- if `max parallel ≤ 4` → proceed; default cap is `4`
- if `max parallel > 4` → **stop and ask the user**:

  > Architect proposes up to N concurrent sub-agents in wave X. Default cap is 4. What max do you want? (4 / 6 / 8 / custom)

  Then split oversized groups into waves of the chosen cap.

Record the chosen cap in `PLAN.md` under `Execution Cap`.

## Forbidden Commit Branches

Architect must declare and enforce that the build never commits on:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

The working branch was set by `/build-init`. If it accidentally falls into the forbidden list, architect must flag it and stop.

## Difficulty → Role → Model

Unless a stricter local rule applies:

- `easy` → `junior-implementer` → `haiku`
- `medium` → `mid-implementer` → `sonnet`
- `hard` → `lead-engineer` → `opus`

Tasks revealing boundary, ownership, migration, or long-lived contract decisions stay `hard` with explicit `architect` involvement noted.

## Verification Mapping

Per-task `verify_commands` must list `{cwd, cmd}` pairs. `cwd` is the repo root (`.`) since this is a single Gradle project with one `app` module.

The Gradle command set:

- assemble (build): `./gradlew :app:assembleDebug`
- unit tests: `./gradlew :app:testDebugUnitTest`
- lint: `./gradlew :app:lintDebug`
- instrumented tests: `./gradlew :app:connectedDebugAndroidTest`

A reasonable default verify is:

```
{ cwd: ., cmd: ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug }
```

Add `./gradlew :app:connectedDebugAndroidTest` for tasks that need instrumented coverage. Architect must check the nearest `AGENTS.md` for stricter local commands and use those when they exist.

## Task Shaping Rules

- split mixed-scope work into separate `easy`, `medium`, `hard` tasks
- never merge a low-risk local edit with a high-risk cross-layer change
- separate implementation from architecture decisions
- shared contracts, schemas, serialization formats, auth, crypto, keystore, BLE pairing/bonding → series step on its own

## Human Gate (Required At End)

When the architect returns, **stop and ask the user**:

> `PLAN.md` and `TASKS.md` are written for `<feature-slug>` v<N>. Total tasks: X. Difficulty split: A easy / B medium / C hard. Parallel cap: K. Branch: `<branch>`. Please review `PLAN.md` and `TASKS.md`. Approve to proceed to `/build-execute`, or revise?

Do not auto-run `/build-execute`. Wait for explicit user approval.

## Routing References

- `.claude/agents/roles/architect.md`
- `.claude/agents/roles/junior-implementer.md`
- `.claude/agents/roles/mid-implementer.md`
- `.claude/agents/roles/lead-engineer.md`
- `.claude/agents/rules/routing-rules.md`

## Output

Return:

- feature slug and version
- task count by difficulty
- **impact summary** — layers/packages touched + any HIGH/CRITICAL blast-radius rows
- parallel groups, waves, cap
- branching and commit strategy
- recommended reviewer path
- **next command to run (after user approval):** `/build-execute <feature-slug>`
