# AGENTS.md - Sā BLE mesh intercom (Android / Kotlin)

## Project Overview

This repository is a single-module **Android application** written in Kotlin.
It builds **Sā**, a Bluetooth Low Energy (BLE) mesh audio intercom for groups of
riders (motorcyclists / cyclists). Phones form a self-healing BLE mesh and relay
compressed voice audio between earpieces. See [`plan.md`](./plan.md) for the full
design document.

This is **not** a monorepo. There is one deployable unit: the `app` module.
Read this file first, then the nearest local `AGENTS.md` (if any) and the relevant
`.claude/standards/` files for the area being edited.

## Repo Topology

- `app/` — the Android application module (Kotlin)
  - `app/src/main/java/com/rajmaharjan/` — application code, organized by layer
  - `app/src/main/res/` — Android resources
  - `app/src/test/` — unit tests (JVM)
  - `app/src/androidTest/` — instrumented tests (device / emulator)
- Gradle build (Kotlin DSL): `build.gradle.kts`, `settings.gradle.kts`, `gradle/`

Shared agentic support material lives under:

- [`.claude/context`](./.claude/context)
- [`.claude/standards`](./.claude/standards)
- [`.claude/agents`](./.claude/agents)

## Architecture Layers

The design splits the app into the layers below (see `plan.md` §"Suggested
Implementation Layers"). Each maps to a package under `com.rajmaharjan`:

- `ble` — BLE Communication Layer: wraps `BluetoothAdapter` / `BluetoothGatt`;
  discovery, pairing, connect/disconnect.
- `connection` — Connection Manager: tracks connected peers + RSSI; auto-reconnect.
- `routing` — Routing Engine: distance-vector tables, periodic announcements, TTL,
  route expiry.
- `channel` — Channel Manager: subscriptions; decides play vs relay vs both.
- `security` — Security Layer: keypair generation, key exchange, sign/verify
  (optional encryption later).
- `audio` — Audio Handler: capture, compression, playback.
- `serialization` — binary encode/decode for all message types.

These are boundaries, not just folders. Keep behavior in the layer that owns it;
do not move logic across layers casually.

## Shared Architecture Rules

- Respect layer ownership and existing boundaries.
- Prefer existing local patterns over inventing new app-wide patterns.
- Make changes in the layer that owns the behavior, data, or wire contract.
- Coordinate carefully in high-risk areas:
  - security: keypair handling, signing/verification, key exchange
  - BLE connection lifecycle and reconnect
  - routing correctness (TTL, loops, route expiry)
  - serialization wire format (binary message layout)
  - audio capture/playback permissions and real-time constraints
- A behavior change often requires aligned updates across:
  - the owning layer
  - the binary message format (if the wire shape changes)
  - tests
  - docs

## Wire Contracts

The BLE message formats (routing announcement, audio packet, ack, pairing) are the
app's internal **wire contract**. Treat the binary layout as a coordination surface:
a change to any field shape must update the serialization layer, every producer and
consumer of that message, and the docs in `.claude/context/data-models/`.

## Source-Of-Truth References

- design document: [`plan.md`](./plan.md)
- app/layer context: [`.claude/context/services`](./.claude/context/services)
- message formats / data models: [`.claude/context/data-models`](./.claude/context/data-models)
- internal API surface: [`.claude/context/api-catalogs`](./.claude/context/api-catalogs)
- integration notes (BLE / Android platform): [`.claude/context/integrations`](./.claude/context/integrations)
- language standards: [`.claude/standards/languages`](./.claude/standards/languages)
- framework standards: [`.claude/standards/frameworks`](./.claude/standards/frameworks)
- agent roles: [`.claude/agents/roles`](./.claude/agents/roles)
- agent rules: [`.claude/agents/rules`](./.claude/agents/rules)
- GitNexus guide: [`.claude/gitnexus.md`](./.claude/gitnexus.md)

> Stack standards: [`.claude/standards/languages/kotlin.md`](./.claude/standards/languages/kotlin.md)
> and [`.claude/standards/frameworks/android.md`](./.claude/standards/frameworks/android.md).

## Agent Boundaries

- `project-manager` — intake, user story, business value, acceptance criteria,
  impacted layers, risk framing, implementation tier, reviewer path.
- `junior-implementer` — small, local, low-risk edits within one layer.
- `mid-implementer` — moderate work within one layer or a well-understood slice.
- `lead-engineer` — cross-layer, high-risk, wire-contract-affecting work.
- `architect` — ownership boundaries, long-lived patterns, protocol decisions.
- `reviewer` — findings-first review for correctness, guards, standards, regressions,
  tests, and rollout risk.

Routing and review policy:

- use [routing rules](./.claude/agents/rules/routing-rules.md) to choose the tier
- use [review routing rules](./.claude/agents/rules/review-routing-rules.md) for the review path

## PM-First Start

Non-trivial work should start from a PM-created user story producing: user story,
business value, acceptance criteria, impacted layers, risks, recommended tier, and
recommended reviewer path. See [`.claude/agents/roles/project-manager.md`](./.claude/agents/roles/project-manager.md).

Exception: very small, purely mechanical requests can proceed directly when risk is low.

## Standards Precedence

When instructions conflict, resolve in this order:

1. task-specific constraints
2. local module `AGENTS.md`
3. root `AGENTS.md`
4. framework standard (`.claude/standards/frameworks/`)
5. language standard (`.claude/standards/languages/`)
6. generic external workflows (SUPERPOWERS, caveman, repomix)

Generic external workflows are optimization aids only. They must not override
repository rules, module-local rules, or standards.

## GitNexus

Use GitNexus first for code search, exploration, and dependency tracing. Fall back to
grep/ripgrep/`explore` only when GitNexus is unavailable, errors, the index is stale
and cannot be refreshed, or it returns nothing usable — and say so when you do.

Operational pattern:

1. `query` to find the relevant flow or symbol cluster
2. `context` before editing shared logic
3. `impact` before changing risky shared symbols or the wire format
4. `detect_changes` before review to understand affected scope

See [`.claude/gitnexus.md`](./.claude/gitnexus.md).

## SUPERPOWERS

Use SUPERPOWERS as a workflow accelerator (brainstorming, plan writing, plan
execution, structured review), not as a policy layer. It decides *how* to work; local
docs (`AGENTS.md`, `.claude/standards/`, `.claude/commands/`, `.vibe/`) decide what is
allowed, required, risky, and correct. If SUPERPOWERS guidance conflicts with repo
docs, follow repo docs.

## Caveman

`caveman` is a context-optimization / token-reduction tool. Use it for compact
structural overviews before deep work. It is not documentation and not authority. If
`caveman` and the code disagree, trust the code. Do not rely on it alone for
line-accurate reasoning, exact config values, security decisions, or wire-format
details.

## Claude Memory

Use `claude-mem` to retain durable project knowledge across sessions. Normal flow:

1. Read this root `AGENTS.md`
2. Read the nearest local `AGENTS.md` / `README.md`
3. Consult `claude-mem` for prior decisions, sharp edges, known risks
4. Inspect current code before changing it
5. Update `claude-mem` with durable learnings after the task

Capture durable, high-signal facts (layer boundaries, wire-format invariants,
security rules, BLE/Android footguns, the right per-task commands). Do **not** store
secrets, private keys, tokens, or raw user audio/PII.

## Setup Instructions

Initialize `claude-mem` from the repository root so memory covers the whole app.
Suggested project label: `Sā: Android/Kotlin BLE mesh audio intercom`.

<!-- gitnexus:start -->
# GitNexus — Code Intelligence

This project is indexed by GitNexus as **Sa** (3341 symbols, 6757 relationships, 95 execution flows). Use the GitNexus MCP tools to understand code, assess impact, and navigate safely.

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
| `gitnexus://repo/Sa/context` | Codebase overview, check index freshness |
| `gitnexus://repo/Sa/clusters` | All functional areas |
| `gitnexus://repo/Sa/processes` | All execution flows |
| `gitnexus://repo/Sa/process/{name}` | Step-by-step execution trace |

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
