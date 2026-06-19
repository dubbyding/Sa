# CLAUDE.md - repo runtime notes

Read `AGENTS.md` first.

## Repo Pointers

Use these as the main companion references while working:

- root guide: [AGENTS.md](./AGENTS.md)
- repo context: [`.claude/context`](./.claude/context)
- language and framework standards: [`.claude/standards`](./.claude/standards)
- agent roles and rules: [`.claude/agents`](./.claude/agents)
- GitNexus guide: [`.claude/gitnexus.md`](./.claude/gitnexus.md)

This is one git repository with a single Android application module named `app` (Kotlin). The app is layered by package under `com.rajmaharjan`: `ble`, `connection`, `routing`, `channel`, `security`, `audio`, and `serialization`.

Use `AGENTS.md` and `.claude/context/` for repo documentation.
Use `.claude/standards/` for coding standards.
Use `.claude/agents/` for roles and routing rules.

## Build Pipeline

For non-trivial work, use the repo-local build pipeline. Each step waits for human approval before the next.

1. `/build-init <feature-slug> [<TICKET>] <requirement>` — folder + GitNexus refresh + USER_STORY.md + GOAL.md (PM, sonnet); creates the ticket branch `<TICKET>` (bare ticket name, e.g. `GSB2-115`) or `feature/<slug>` off the current branch in this repo (never a forbidden branch)
2. `/build-plan [<slug>]` — architect (opus) writes PLAN.md + TASKS.md with difficulty, role, model, parallel groups (disjoint files), `{cwd, cmd}` verify commands, branching strategy; asks for parallel cap if proposed > 4
3. `/build-execute [<slug>]` — dispatch implementers (haiku/sonnet/opus). Per-task status files, retry budget (3 attempts → tier escalation), per-task verify + reviewer + security-review for high-risk paths; pause after each wave
4. `/build-review [<slug>]` — refresh GitNexus + cross-cutting review
5. `/build-commit [<slug>]` — commits the build's changes in this one repo, grouped by changed layer/package (or `agentic` for `.claude/**`, `.vibe/**`, root config); lazily creates the feature branch if needed; forbidden-branch hard stop; secret scan; commits are subject-only — no body, no `Co-Authored-By` (or any) trailer, no AI attribution (lone exception: a required `BREAKING CHANGE:` footer)
6. `/build-pr [<slug>] [--draft]` — opens one PR for this repo against its base branch; uses `.github/pull_request_template.md` when present; auto-draft on non-blocking findings; no AI attribution in commits or PR body
7. `/build-recap [<slug>]` — finalize RECAP.md + update `.claude/context/builds/<slug>.md` for `v<N+1>`

Utility commands (any time):

- `/build-status [<slug>]` — current state, per-task status table, blockers
- `/build-switch <slug>|list` — set the active build pointer
- `/build-abort [<slug>] [--revert-branch] [reason: <text>]` — clean exit, never destructive
- `/build-replan [<slug>] reason: <text>` — architect re-engages mid-execute; done tasks frozen, snapshot kept
- `/build-doc <slug> <task-id>` — haiku sub-agent writes the per-task implementation doc at `.vibe/builds/<slug>/v<N>/docs/T<id>.md` (ticket header + AC pass/fail + tech body). Run after a task reaches `done`.
- `/build-help` — print the whole pipeline

Forbidden commit branches (hard stop in `/build-commit` and `/build-pr`): `main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`.

Layout: `.vibe/builds/<slug>/v<N>/{USER_STORY,GOAL,PLAN,TASKS,RECAP}.md` plus per-task status files under `tasks/T<id>.status.md`. Canonical reference for future builds at `.claude/context/builds/<slug>.md`.

## Common Commands

The app is a single Gradle module named `app`. The common commands are:

- `./gradlew :app:assembleDebug` — build the debug APK
- `./gradlew :app:testDebugUnitTest` — run JVM unit tests
- `./gradlew :app:lintDebug` — run Android Lint
- `./gradlew :app:connectedDebugAndroidTest` — run instrumented tests on a device/emulator

Prefer these Gradle tasks over calling underlying tools directly.

## Planning Expectations

- Start from `AGENTS.md`.
- For non-trivial work, begin from a PM-created user story with:
  - business value
  - acceptance criteria
  - impacted layers/areas
  - risks
  - implementation tier
  - reviewer path
- Use `.claude/context` to orient before editing.
- **Always use GitNexus for code search, exploration, and dependency tracing.** Use `gitnexus_query`/`gitnexus_context`/`gitnexus_impact` first. Only fall back to grep, ripgrep, or file search (including the `explore` agent) when GitNexus is unavailable, fails, or returns nothing usable — and say so when you do.
- Use `.claude/agents/rules/routing-rules.md` to decide whether work belongs with junior, mid, lead, or architect.
- Treat cross-layer changes (touching `ble`, `connection`, `routing`, `channel`, `security`, `audio`, or `serialization` together) as explicit coordination work, not incidental edits.

## Implementation Expectations

- Follow `AGENTS.md` plus applicable `.claude/standards/` files (`languages/kotlin.md`, `frameworks/android.md`, `languages/git.md`).
- Use the matching tier role under `.claude/agents/roles/combinations/` (`kotlin-android-junior.md`, `kotlin-android-mid.md`, `kotlin-android-lead.md`).
- Keep layer ownership and protocol/contract boundaries intact.
- Update tests, config, and docs when they are part of the changed behavior.
- In high-risk areas such as security/crypto, BLE connection and pairing, routing, channel state machines, serialization/protocol changes, and persistence/migrations, verify exact behavior from code rather than summaries alone.
- When GitNexus is available, use `context` or `impact` before changing shared symbols or risky flows.

## Review Expectations

- Review should be findings-first.
- Review against:
  - user story or acceptance criteria
  - local and root guards
  - language standards
  - framework standards
  - regression risk
  - missing tests
  - rollout or contract risk
- Use [`.claude/agents/roles/reviewer.md`](./.claude/agents/roles/reviewer.md) as the default reviewer profile.
- Use [`.claude/agents/rules/review-routing-rules.md`](./.claude/agents/rules/review-routing-rules.md) to choose the preferred review path or fallback reviewer route.
- When GitNexus is available, use `detect_changes` on the change set and `impact` on shared symbols before final review in non-trivial work.

## Standards Precedence

When guidance conflicts, use this order:

1. task-specific constraints
2. root `AGENTS.md`
3. framework standard
4. language standard
5. generic external workflows

In practice:

- use `AGENTS.md` and `.claude/standards/` files to decide correctness and allowed behavior
- use SUPERPOWERS, caveman, repomix, and similar tools only as workflow aids
- never let a generic workflow override repo rules

## SUPERPOWERS Workflow

Use SUPERPOWERS for workflow structure only.

- Good uses:
  - brainstorming options
  - writing plans for multi-step work
  - executing approved plans in order
  - maintaining a consistent plan -> implement -> review rhythm
- Not valid uses:
  - replacing repository standards
  - overriding `AGENTS.md`
  - skipping `.claude/standards/`, hooks, or project docs
  - bypassing `.vibe/` guidance where present

When the repo has local workflow commands or SUPERPOWERS mappings, treat them as wrappers around local standards, not as independent authority.
If SUPERPOWERS guidance conflicts with repo docs, follow repo docs.

## Caveman Workflow

Use `caveman` as a token-saving optimization tool.

- At session start:
  - use it for a quick map of a large subsystem if needed
  - then read the real project docs and source files
- During implementation:
  - use it to narrow search space, not to justify exact behavior
  - verify all important conclusions in code before editing
- Do not use it as a replacement for:
  - `AGENTS.md`
  - `README.md`
  - direct code inspection
  - tests and validation

Prefer `caveman` for large-scale orientation and repeated context compression.
Do not rely on it alone for security, crypto, migrations, or permission logic.

## Claude Memory Workflow

Use `claude-mem` as a persistent aid for this repo.

- At session start:
  - read `AGENTS.md`
  - consult `claude-mem` for durable notes about the area you are touching
- During implementation:
  - verify memory against the live code before acting on it
  - do not rely on memory alone for current behavior
- At session end:
  - write back only durable, reusable knowledge
  - never store secrets, tokens, raw PII, or one-off scratch notes

## What To Save

Prefer saving:

- cross-layer invariants
- high-risk change surfaces
- important repo conventions
- architectural decisions
- recurring pitfalls and coordination requirements

Do not save credentials, customer data, or speculative notes.

<!-- gitnexus:start -->
# GitNexus — Code Intelligence

This project is indexed by GitNexus as **app** (90 symbols, 77 relationships, 0 execution flows). Use the GitNexus MCP tools to understand code, assess impact, and navigate safely.

> Index stale? Run `node .gitnexus/run.cjs analyze` from the project root — it auto-selects an available runner. No `.gitnexus/run.cjs` yet? `npx gitnexus analyze` (npm 11 crash → `npm i -g gitnexus`; #1939).

## Always Do

- **MUST run impact analysis before editing any symbol.** Before modifying a function, class, or method, run `impact({target: "symbolName", direction: "upstream"})` and report the blast radius (direct callers, affected processes, risk level) to the user.
- **MUST run `detect_changes()` before committing** to verify your changes only affect expected symbols and execution flows. For regression review, compare against the default branch: `detect_changes({scope: "compare", base_ref: "main"})`.
- **MUST warn the user** if impact analysis returns HIGH or CRITICAL risk before proceeding with edits.
- When exploring unfamiliar code, use `query({query: "concept"})` to find execution flows instead of grepping. It returns process-grouped results ranked by relevance.
- When you need full context on a specific symbol — callers, callees, which execution flows it participates in — use `context({name: "symbolName"})`.

## Never Do

- NEVER edit a function, class, or method without first running `impact` on it.
- NEVER ignore HIGH or CRITICAL risk warnings from impact analysis.
- NEVER rename symbols with find-and-replace — use `rename` which understands the call graph.
- NEVER commit changes without running `detect_changes()` to check affected scope.

## Resources

| Resource | Use for |
|----------|---------|
| `gitnexus://repo/app/context` | Codebase overview, check index freshness |
| `gitnexus://repo/app/clusters` | All functional areas |
| `gitnexus://repo/app/processes` | All execution flows |
| `gitnexus://repo/app/process/{name}` | Step-by-step execution trace |

## CLI

| Task | Read this skill file |
|------|---------------------|
| Understand architecture / "How does X work?" | `.claude/skills/gitnexus/gitnexus-exploring/SKILL.md` |
| Blast radius / "What breaks if I change X?" | `.claude/skills/gitnexus/gitnexus-impact-analysis/SKILL.md` |
| Trace bugs / "Why is X failing?" | `.claude/skills/gitnexus/gitnexus-debugging/SKILL.md` |
| Rename / extract / split / refactor | `.claude/skills/gitnexus/gitnexus-refactoring/SKILL.md` |
| Tools, resources, schema reference | `.claude/skills/gitnexus/gitnexus-guide/SKILL.md` |
| Index, status, clean, wiki CLI commands | `.claude/skills/gitnexus/gitnexus-cli/SKILL.md` |

<!-- gitnexus:end -->

