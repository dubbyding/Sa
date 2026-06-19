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
   - read `AGENTS.md`, `.vibe/GUARDS.md`, nearest local `AGENTS.md`
   - read this build's `USER_STORY.md` and `GOAL.md`
   - read prior version's `RECAP.md` if it exists
   - read `.claude/agents/rules/routing-rules.md`
   - use GitNexus (`query`, `context`, `impact`) to map affected code paths and blast radius before planning
   - run the **Cross-Project Blast Radius** procedure (see section below) to assess multi-repo impact, not just the primary service
5. The architect writes `PLAN.md` with:
   - implementation approach
   - major phases
   - service ownership
   - **branching and commit strategy**: confirm working branch name (already set by `/build-init`), commit cadence (per task vs per wave), forbidden branches
   - validation strategy (per-task build+test commands per affected stack)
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
   - `affected_stack`: `java-springboot` | `typescript-nestjs` | `typescript-next` | `typescript-vite` | `dart-flutter`
   - `verify_commands` (list of `{cwd, cmd}` pairs — see Verification Mapping; cwd is **required** and is the relative path from repo root to the project the command runs in)
   - `risk`
   - `acceptance_checks`
   - `rollback_notes`
   - `reviewer_path`

## Cross-Project Blast Radius (Multi-Repo Impact)

Before finalizing tasks, the architect MUST assess blast radius across **every repo the change touches**, not only the primary service. The project services are separate repos that talk via REST + Kafka, so a single change frequently ripples across projects.

Procedure (do all four):

1. **Discover which repos are in play.** Cross-repo search via the GitNexus `project` group:
   - MCP: `query({repo: "@workspace", query: "<concept>"})` (group mode — results merged across all 9 member repos)
   - CLI: `node .gitnexus/run.cjs group query project "<concept>"`
   - This is **ranked retrieval (discovery), not exhaustive** — use it to identify candidate repos, then drill in. It will not hand you the whole multi-repo truth in one call.
2. **Per-repo `impact` on each shared/changed symbol — IN THAT SYMBOL'S OWN REPO.** For every symbol you plan to modify: `impact({repo: "<repo>", target: "<symbol>", direction: "upstream"})`. Single-repo `impact` is the **reliable** blast-radius tool. Report direct callers, affected processes, and risk per repo.
3. **Trace cross-service seams by reading code.** For each REST hop (client ↔ controller) and Kafka event (producer ↔ consumer) that crosses a repo boundary: confirm the downstream consumer from code, then run per-repo `impact` on the consumer-side handler **in its own repo**. Do NOT rely on the group's cross-repo `impact` / contract bridge — it does not reliably surface cross-repo links in this GitNexus build (most contracts resolve to synthetic uids; the bridge reader is defective). Treat any group cross-repo impact result as a hint only, never as an authoritative blast-radius claim.
4. **Record a per-repo impact table** in `PLAN.md` (Risk / Impact section): one row per `(symbol, repo)` with direct/upstream counts, affected processes/flows, and risk level. Flag every HIGH/CRITICAL explicitly and call it out at the Human Gate.

Coverage caveat: GitNexus indexes can be stale — check `list_repos`. If an affected repo is behind HEAD, say so in `PLAN.md` and verify the seam from code rather than trusting the graph.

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

Per-task `verify_commands` must list `{cwd, cmd}` pairs. `cwd` is the project directory relative to the repo root. Without `cwd`, commands run from the monorepo root and fail.

By stack:

- `java-springboot` (`account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, `userdata-api`):
  ```
  { cwd: <service-dir>, cmd: ./gradlew clean test build }
  ```
- `typescript-nestjs` (`connector-service`):
  ```
  { cwd: connector-service, cmd: npm run lint && npm run build && npm run test }
  ```
- `typescript-next` (`web-app`):
  ```
  { cwd: web-app, cmd: npm run lint && npm run build }
  ```
- `typescript-vite` (`admin-app`):
  ```
  { cwd: admin-app, cmd: npm run lint && npm run type-check && npm run build }
  ```
- `dart-flutter` (`mobile-app`):
  ```
  { cwd: mobile-app, cmd: flutter analyze && flutter test }
  ```

If a task spans multiple stacks, list one `{cwd, cmd}` pair per stack. Architect must check each project's nearest `AGENTS.md` for stricter local commands and use those when they exist.

## Task Shaping Rules

- split mixed-scope work into separate `easy`, `medium`, `hard` tasks
- never merge a low-risk local edit with a high-risk cross-service change
- separate implementation from architecture decisions
- shared contracts, schemas, queues, auth, payments, webhooks → series step on its own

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
- **cross-project impact summary** — repos touched + any HIGH/CRITICAL per-repo blast-radius rows
- parallel groups, waves, cap
- branching and commit strategy
- recommended reviewer path
- **next command to run (after user approval):** `/build-execute <feature-slug>`

