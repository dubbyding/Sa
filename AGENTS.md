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

> Note: Kotlin does not yet ship a dedicated language standard under
> `.claude/standards/languages/`. Use the Java standard as the closest reference
> for JVM/Android conventions until a Kotlin standard is added.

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
