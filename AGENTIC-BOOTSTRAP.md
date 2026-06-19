# Agentic Framework Bootstrap

**Self-contained blueprint to recreate the agentic structure in any other repo/app.**

Paste this whole file into a new project and tell the agent:

> "Recreate every file in this bootstrap at its given path with exact content. Files in **Part 2 (Portable Framework)** are copied verbatim. Files in **Part 3 (Project-Specific Scaffolding)** are templates — keep the structure, replace the-specific names/services/commands with this project's own."

---

## How this file is structured

- **Part 1 — Architecture** — what the framework is and how the pieces fit. Read first.
- **Part 2 — Portable Framework** — files copied **verbatim** into the new repo (commands, roles, rules, standards, skills, vibe templates, settings). These are stack-agnostic; they work in any repo.
- **Part 3 — Project-Specific Scaffolding** — files you **adapt** (context docs, project-config, MCP config). One example of each kind is embedded as a pattern to copy.

### File-block format

Every embedded file sits between two markers, each on its own line at column 0 (the leading-space indentation shown here is only to keep this illustration from being parsed as a real block):

```
  <<<FILE relative/path/from/repo/root>>>
  ...exact file content...
  <<<END>>>
```

So an actual block in Parts 2–3 looks like `<<<FILE path>>>` on its own line, the verbatim content, then `<<<END>>>` on its own line. To rebuild: for each block, create the file at the relative path and write the content between the markers exactly. Create parent directories as needed. (A shell reconstruction script is given at the very end as an alternative to doing it by hand.)

---

# Part 1 — Architecture

## What this is

A structured, multi-agent execution model for **multi-service / monorepo** work. It turns a request into a scoped plan, routes it to the right implementation tier, forces escalation when risk grows, and finishes with an intentionally independent review. The goal is to **reduce avoidable regressions** in high-risk areas (auth, payments, migrations, queues, webhooks, integrations, cross-service contracts).

## Lifecycle

`plan → implement → review → recap`

1. **Planning** — Project Manager role converts the request into a planning packet: user story, business value, acceptance criteria, impacted services, risks, implementation tier, reviewer path.
2. **Implementation** — the right tier (junior / mid / lead / architect) works **inside the owning service boundary**, follows the nearest local `AGENTS.md` + applicable standards, escalates if scope/risk grows.
3. **Review** — a **separate** stage, findings-first, ideally in a different harness than the coding one.
4. **Recap** — closeout: what changed, what was verified, residual risk, durable artifacts to update.

## Roles & tiers

- Roles live in `.claude/agents/roles/`: `project-manager`, `junior-implementer`, `mid-implementer`, `lead-engineer`, `architect`, `reviewer`.
- Stack-specific role profiles live in `.claude/agents/roles/combinations/` (e.g. `java-springboot-mid`, `typescript-react-nextjs-lead`, `dart-flutter-junior`). Use the one matching the code area + tier.
- Routing (which tier) and review routing (which reviewer path) live in `.claude/agents/rules/`.
- Default model tier mapping and escalation triggers live in `.claude/project-config.md`.

## Standards precedence (when guidance conflicts)

1. task-specific constraints
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standard (`.claude/standards/frameworks/`)
5. language standard (`.claude/standards/languages/`)
6. generic external workflows (SUPERPOWERS, caveman, repomix — workflow aids only, never override repo rules)

## The `/build-*` pipeline (`.vibe/builds/`)

A repo-local, human-gated build pipeline. Each step waits for approval. Commands are defined in `.claude/commands/`:

`/build-init` → `/build-plan` → `/build-execute` → `/build-review` → `/build-commit` → `/build-pr` → `/build-recap`

Utilities: `/build-status`, `/build-switch`, `/build-abort`, `/build-replan`, `/build-doc`, `/build-help`.

Artifacts land under `.vibe/builds/<slug>/v<N>/{USER_STORY,GOAL,PLAN,TASKS,RECAP}.md` plus per-task status under `tasks/T<id>.status.md`. Templates for these live in `.vibe/templates/`. The canonical reference for future builds is `.claude/context/builds/<slug>.md`.

**Forbidden commit branches (hard stop):** `main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`.

## Context layer (`.claude/context/`)

Human-readable repo/service reference: `services/`, `api-catalogs/`, `data-models/`, `integrations/`, `repomix/` (generated code packs), `builds/` (canonical build recaps). This layer is **project-specific** — regenerate per repo. `repomix` packs feed the human-readable docs; GitNexus provides graph search / impact / change detection.

## Skills (`.claude/skills/`)

- `gitnexus/` — code-intelligence skill set: exploring, impact-analysis, debugging, refactoring, guide, cli.
- `bug-ledger/` — scaffolds a `bugs/` ledger to track AI-introduced/caught defects across sessions.

## Guards (`.vibe/GUARDS.md`)

Guard checks are woven into every lifecycle stage (plan/implement/review/recap), biasing risk upward for auth, payments, migrations, jobs, integrations.

## Framework flow diagram

See the embedded `.claude/context/agentic-framework-flow.md` for the full mermaid flow and the reviewer-independence rule.

---

# Part 2 — Portable Framework (verbatim)

The following blocks are copied as-is. They are stack-agnostic and define the agentic machinery: top-level `CLAUDE.md` + `AGENTS.md`, `.claude` settings/skills/agents/standards/commands, and the `.vibe` process framework + templates.

> Note on `AGENTS.md`: it is included verbatim because it encodes the operating rules, but its **service inventory and command examples are the project-specific** — keep the rules, swap the service list and commands for the new repo.

<<<FILE CLAUDE.md>>>
# CLAUDE.md - repo runtime notes

Read `AGENTS.md` first.

## Repo Pointers

Use these as the main companion references while working:

- root guide: [AGENTS.md](./AGENTS.md)
- repo context: [`.claude/context`](./.claude/context)
- language and framework standards: [`.claude/standards`](./.claude/standards)
- agent roles and rules: [`.claude/agents`](./.claude/agents)
- GitNexus guide: [`.claude/gitnexus.md`](./.claude/gitnexus.md)

Use `AGENTS.md` and `.claude/context/` for repo and service documentation.
Use `.claude/standards/` for coding standards.
Use `.claude/agents/` for roles and routing rules.

## Build Pipeline

For non-trivial work, use the repo-local build pipeline. Each step waits for human approval before the next.

1. `/build-init <feature-slug> [<TICKET>] <requirement>` — folder + GitNexus refresh + USER_STORY.md + GOAL.md (PM, sonnet); re-bases every project repo off fresh `staging` (dirty/no-staging repos skipped) and switches each to the ticket branch `<TICKET>` (bare ticket name, e.g. `GSB2-115`); meta repo branches off `main`
2. `/build-plan [<slug>]` — architect (opus) writes PLAN.md + TASKS.md with difficulty, role, model, parallel groups (disjoint files), `{cwd, cmd}` verify commands, branching strategy; asks for parallel cap if proposed > 4
3. `/build-execute [<slug>]` — dispatch implementers (haiku/sonnet/opus). Per-task status files, retry budget (3 attempts → tier escalation), per-task verify + reviewer + security-review for high-risk paths; pause after each wave
4. `/build-review [<slug>]` — refresh GitNexus + cross-cutting review
5. `/build-commit [<slug>]` — each project is its own git repo with its own GitHub remote; commits per nested repo that changed plus one in the meta repo for agentic root; lazily creates the feature branch in each touched project repo; forbidden-branch hard stop per repo; secret scan per repo; commits are subject-only — no body, no `Co-Authored-By` (or any) trailer, no AI attribution (lone exception: a required `BREAKING CHANGE:` footer)
6. `/build-pr [<slug>] [--draft]` — opens one PR per nested **project** repo that received commits (skips untouched repos; the meta repo `agentic-meta` is never PR'd — its agentic commits stay on the branch); uses each repo's `.github/pull_request_template.md` when present; cross-links every PR in every other PR body; auto-draft on non-blocking findings; no AI attribution in commits or PR body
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

Use the nearest project `AGENTS.md` for the exact local command set.
Common repo commands by project type:

- Spring services:
  - `./gradlew test`
  - `./gradlew build`
  - `./gradlew bootRun`
  - sometimes `./gradlew rlocal` or `./gradlew rdev`
- `connector-service`:
  - `npm run test`
  - `npm run build`
  - `npm run lint`
  - `npm run format:check`
- `admin-app`:
  - `npm run lint`
  - `npm run type-check`
  - `npm run build`
- `web-app`:
  - `npm run lint`
  - `npm run build`
- `mobile-app`:
  - `flutter test`
  - `flutter analyze`
  - `dart run build_runner build --delete-conflicting-outputs` when codegen changes

Prefer project-defined commands over calling underlying tools directly when the local docs specify wrappers.

## Planning Expectations

- Start from `AGENTS.md`, then the nearest local `AGENTS.md`.
- For non-trivial work, begin from a PM-created user story with:
  - business value
  - acceptance criteria
  - impacted services
  - risks
  - implementation tier
  - reviewer path
- Use `.claude/context` to orient before editing.
- **Always use GitNexus for code search, exploration, and dependency tracing.** Use `gitnexus_query`/`gitnexus_context`/`gitnexus_impact` first. Only fall back to grep, ripgrep, or file search (including the `explore` agent) when GitNexus is unavailable, fails, or returns nothing usable — and say so when you do.
- Use `.claude/agents/rules/routing-rules.md` to decide whether work belongs with junior, mid, lead, or architect.
- Treat cross-service changes as explicit coordination work, not incidental edits.

## Implementation Expectations

- Follow the nearest local `AGENTS.md` plus applicable `.claude/standards/` files.
- Use the matching stack role under `.claude/agents/roles/combinations/` when working in a specific stack.
- Keep service ownership and contract boundaries intact.
- Update tests, config, and docs when they are part of the changed behavior.
- In high-risk areas such as auth, payments, migrations, queues, webhooks, and integrations, verify exact behavior from code rather than summaries alone.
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
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standard
5. language standard
6. generic external workflows

In practice:

- use `AGENTS.md` files and `.claude/standards/` files to decide correctness and allowed behavior
- use SUPERPOWERS, caveman, repomix, and similar tools only as workflow aids
- never let a generic workflow override repo or service rules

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

When a project has local workflow commands or SUPERPOWERS mappings, treat them as wrappers around local standards, not as independent authority.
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
  - project `README.md`
  - direct code inspection
  - tests and validation

Prefer `caveman` for large-scale orientation and repeated context compression.
Do not rely on it alone for security, money movement, migrations, or permission logic.

## Claude Memory Workflow

Use `claude-mem` as a persistent aid for this monorepo.

- At session start:
  - read `AGENTS.md`
  - read the nearest project-level `AGENTS.md`
  - consult `claude-mem` for durable notes about the area you are touching
- During implementation:
  - verify memory against the live code before acting on it
  - do not rely on memory alone for current behavior
- At session end:
  - write back only durable, reusable knowledge
  - never store secrets, tokens, raw PII, or one-off scratch notes

## What To Save

Prefer saving:

- cross-service invariants
- high-risk change surfaces
- important repo conventions
- architectural decisions
- recurring pitfalls and coordination requirements

Do not save credentials, customer data, or speculative notes.

<!-- gitnexus:start -->
# GitNexus — Code Intelligence

This project is indexed by GitNexus as **agentic-meta** (90 symbols, 77 relationships, 0 execution flows). Use the GitNexus MCP tools to understand code, assess impact, and navigate safely.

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
| `gitnexus://repo/agentic-meta/context` | Codebase overview, check index freshness |
| `gitnexus://repo/agentic-meta/clusters` | All functional areas |
| `gitnexus://repo/agentic-meta/processes` | All execution flows |
| `gitnexus://repo/agentic-meta/process/{name}` | Step-by-step execution trace |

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

<<<END>>>

<<<FILE AGENTS.md>>>
# AGENTS.md - project backend monorepo

## Project Overview

This repository is a multi-project monorepo for the the platform. It contains several independently deployable backend services plus web and mobile clients:

- Spring services: `account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, `userdata-api`
- Node/Nest service: `connector-service`
- Frontends: `admin-app`, `web-app`, `mobile-app`

This repo is organized around deployable units rather than a single runtime.
Read the nearest project-level `AGENTS.md` after this file for service-specific architecture, commands, and guardrails.

## Repo Topology

Top-level deployable units:

- `account-service`
- `authentication-api`
- `couponcode-service`
- `notification-service`
- `transaction-service`
- `userdata-api`
- `connector-service`
- `admin-app`
- `web-app`
- `mobile-app`

Shared repo support material lives under:

- [`.claude/context`](</C:/Users/Lenovo/Documents/workspace/.claude/context>)
- [`.claude/standards`](</C:/Users/Lenovo/Documents/workspace/.claude/standards>)
- [`.claude/agents`](</C:/Users/Lenovo/Documents/workspace/.claude/agents>)

## Project Or Service Index

- `account-service`
  - wallet, bank account, Plaid, partner account, and account-domain behavior
  - reference: [account-service context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/account-service.md>)
- `authentication-api`
  - authentication authority, token issuance, device and social auth
  - reference: [authentication-api context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/authentication-api.md>)
- `couponcode-service`
  - referrals, coupons, campaigns, and promotional logic
  - reference: [couponcode-service context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/couponcode-service.md>)
- `notification-service`
  - email, SMS, OTP, push, and notification events
  - reference: [notification-service context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/notification-service.md>)
- `transaction-service`
  - transfers, payouts, refunds, transaction state machines, and financial side effects
  - reference: [transaction-service context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/transaction-service.md>)
- `userdata-api`
  - user profile, KYC, KYB, biometrics, and user-data ownership
  - reference: [userdata-api context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/userdata-api.md>)
- `connector-service`
  - partner integrations, OAuth flows, Kafka, Redis/BullMQ, and provider orchestration
  - reference: [connector-service context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/connector-service.md>)
- `admin-app`
  - internal admin and operations interface
  - reference: [admin-app context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/admin-app.md>)
- `web-app`
  - customer-facing Next.js web app
  - reference: [web-app context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/web-app.md>)
- `mobile-app`
  - Flutter client app and shared design-system package
  - reference: [mobile-app context](</C:/Users/Lenovo/Documents/workspace/.claude/context/services/mobile-app.md>)

## Shared Architecture Rules

- Respect service ownership and existing boundaries.
- Treat top-level directories as independently deployable units.
- Prefer existing local patterns over inventing new repo-wide patterns.
- Make changes in the service or app that owns the behavior, data, or external contract.
- Do not move logic across service boundaries casually just because another service is easier to edit.
- Coordinate carefully in high-risk areas:
  - auth and permissions
  - payouts, refunds, balances, and transaction state
  - schema migrations and data backfills
  - queues, Kafka, schedulers, and webhooks
  - external integrations
- Backend changes often require aligned updates across:
  - controller or route
  - service layer
  - config
  - contract or event shape
  - tests
  - docs

## Service Boundaries And Communication Contracts

This repo is not a single-project codebase with one delivery path.
It is a multi-service, multi-project monorepo with explicit ownership and communication boundaries.

Working rules:

- treat service boundaries as real design boundaries
- treat API, event, webhook, schema, and env contracts as coordination surfaces
- prefer local changes when the behavior is owned locally
- require cross-service changes when the contract itself changes

Cross-service changes are usually required when a task changes:

- API request or response shape
- Kafka topic payloads or consumer expectations
- webhook payload handling or callback semantics
- auth scopes, token assumptions, or internal client behavior
- schema shape, migration sequencing, or shared data expectations
- external integration behavior relied on by another service or client

If a task crosses one of those boundaries:

- identify all impacted services first
- update each affected contract owner deliberately
- do not treat one service as the accidental source of truth for another

## Source-Of-Truth References

High-value repo references:

- repo context: [`.claude/context/repo-overview.md`](</C:/Users/Lenovo/Documents/workspace/.claude/context/repo-overview.md>)
- service docs: [`.claude/context/services`](</C:/Users/Lenovo/Documents/workspace/.claude/context/services>)
- API catalogs: [`.claude/context/api-catalogs`](</C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs>)
- data models: [`.claude/context/data-models`](</C:/Users/Lenovo/Documents/workspace/.claude/context/data-models>)
- integration guides: [`.claude/context/integrations`](</C:/Users/Lenovo/Documents/workspace/.claude/context/integrations>)
- language standards: [`.claude/standards/languages`](</C:/Users/Lenovo/Documents/workspace/.claude/standards/languages>)
- framework standards: [`.claude/standards/frameworks`](</C:/Users/Lenovo/Documents/workspace/.claude/standards/frameworks>)
- agent roles: [`.claude/agents/roles`](</C:/Users/Lenovo/Documents/workspace/.claude/agents/roles>)
- agent rules: [`.claude/agents/rules`](</C:/Users/Lenovo/Documents/workspace/.claude/agents/rules>)
- GitNexus guide: [`.claude/gitnexus.md`](</C:/Users/Lenovo/Documents/workspace/.claude/gitnexus.md>)

## Agent Boundaries

- `project-manager`
  - intake, user story creation, business value, acceptance criteria, impacted services, risk framing, implementation tier, reviewer path
- `junior-implementer`
  - small, local, low-risk edits within one clear stack slice
- `mid-implementer`
  - moderate work within one service, app, or well-understood stack boundary
- `lead-engineer`
  - cross-module, high-risk, contract-affecting, or rollout-sensitive implementation
- `architect`
  - ownership boundaries, long-lived patterns, migration strategy, and architecture decisions
- `reviewer`
  - findings-first review for correctness, guards, standards, regressions, tests, and rollout risk

Routing and review policy:

- use [routing rules](</C:/Users/Lenovo/Documents/workspace/.claude/agents/rules/routing-rules.md>) to choose `junior`, `mid`, `lead`, or `architect`
- use [review routing rules](</C:/Users/Lenovo/Documents/workspace/.claude/agents/rules/review-routing-rules.md>) to choose the preferred review path

## PM-First Start

Implementation should start from a PM-created user story by default.

Before non-trivial coding begins, the PM flow should produce:

- user story
- business value
- acceptance criteria
- impacted services
- risks
- recommended implementation tier
- recommended reviewer path

See [`.claude/agents/roles/project-manager.md`](</C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/project-manager.md>).

Exception:

- very small, purely mechanical requests can proceed directly if the user clearly wants immediate execution and risk is low

## Standards Precedence

When instructions conflict, resolve them in this order:

1. task-specific constraints
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standard
5. language standard
6. generic external workflows

Interpretation rules:

- `task-specific constraints` means the explicit requirements of the current user request, plus any narrow task instructions attached to the current work.
- `local service AGENTS.md` means the nearest project or service `AGENTS.md` for the area being edited.
- `framework standard` means the relevant file under [`.claude/standards/frameworks`](</C:/Users/Lenovo/Documents/workspace/.claude/standards/frameworks>) for the framework in use.
- `language standard` means the relevant file under [`.claude/standards/languages`](</C:/Users/Lenovo/Documents/workspace/.claude/standards/languages>) for the language in use.
- `generic external workflows` includes tools or methods such as SUPERPOWERS, caveman, repomix, or similar workflow accelerators and reference systems.

Conflict-resolution rules:

- If a lower-precedence source conflicts with a higher-precedence source, follow the higher-precedence source.
- Use framework and language standards to fill in defaults when task or repo docs are silent.
- Generic external workflows are optimization aids only. They must not override repository rules, service-local rules, or standards.
- If two sources at the same level appear to conflict, prefer the one nearest to the code being changed and call out the ambiguity in your notes or follow-up docs.

## GitNexus

**Always use GitNexus first for code search, exploration, and dependency tracing.** It is the default search tool in this repo — use it before grep, ripgrep, file search, or the `explore` agent. Only fall back to those tools when GitNexus is unavailable, errors out, the index is stale and can't be refreshed, or it returns nothing usable; when you fall back, say so explicitly and explain why.

Use GitNexus in this repo as a code-intelligence layer for:

- graph search
- blast radius analysis
- change detection

It should help agents understand structure faster, but it does not replace:

- root or local `AGENTS.md`
- `.claude/context/`
- `.claude/standards/`
- `.vibe/GUARDS.md`
- exact source-code inspection
- tests and rollout reasoning

Recommended root command:

```bash
GITNEXUS_NO_GITIGNORE=1 npx gitnexus analyze --skills --skip-agents-md
```

Use GitNexus most often in high-risk flows:

- auth and permissions
- payouts, refunds, balances, and transaction state
- migrations and backfills
- queues, Kafka, schedulers, and webhooks
- external provider integrations
- cross-service contract changes

Preferred operational pattern:

1. use `query` to find the relevant process or symbol cluster
2. use `context` before editing shared logic
3. use `impact` before changing risky shared symbols or contracts
4. use `detect_changes` before review to understand affected processes

See [`.claude/gitnexus.md`](</C:/Users/Lenovo/Documents/workspace/.claude/gitnexus.md>) for the repo-specific integration note.

## SUPERPOWERS

SUPERPOWERS should be used in this repo as a workflow accelerator, not as a policy layer.

### What To Adopt

Adopt the generic workflow skills that improve execution quality:

- brainstorming for option generation and approach comparison
- plan writing for multi-step tasks
- plan execution for structured implementation
- review/check-oriented command flows where a project already defines them

These are useful because this monorepo has large, high-risk surfaces and benefits from explicit planning before edits.

### Generic Workflow Skills vs Project Rules

Treat these as generic workflow skills:

- brainstorming
- writing plans
- executing plans
- status/progress framing
- structured review/check loops

Treat these as project-specific rules that SUPERPOWERS must not override:

- root `AGENTS.md`
- nearest project-level `AGENTS.md`
- local `CLAUDE.md`
- `.claude/standards/`
- `.claude/hooks/`
- `.claude/commands/`
- `.vibe/` files where present
- service-specific docs and invariants already documented in code or README files

In short:

- SUPERPOWERS decides how to work
- local docs decide what is allowed, required, risky, and correct

### How SUPERPOWERS Should Be Used Here

Use SUPERPOWERS to:

- structure ambiguous work before editing
- keep large changes sequenced and reviewable
- improve consistency of plan -> implement -> review cycles
- reduce skipped reasoning on risky repo areas

Do not use SUPERPOWERS to:

- replace repository onboarding
- skip reading local standards
- invent rules that conflict with existing project docs
- bypass `.vibe/` UX guidance in projects that use it
- weaken safety checks around auth, money movement, jobs, FSMs, or migrations

### Relationship To Local Standards and `.vibe/`

SUPERPOWERS should complement local repository controls in this order:

1. Read root `AGENTS.md`
2. Read the nearest project `AGENTS.md`
3. Read local `CLAUDE.md` and `.claude/standards/` if present
4. Read `.vibe/` if the project uses it for design or invariant guidance
5. Then use SUPERPOWERS to organize the work

Rules for projects with `.vibe/`:

- `.vibe/VIBE.md` defines design and interaction intent
- `.vibe/GUARDS.md` defines invariants that must survive implementation
- SUPERPOWERS may help apply those files consistently, but may not replace them

### Repo Integration Note

Use SUPERPOWERS in this monorepo as a generic workflow helper for planning, execution, and review.
It complements local standards, `AGENTS.md`, and `.vibe/` by making work more structured, but it never overrides repository rules, service invariants, or project-specific UX guards.

## Caveman

`caveman` is a context optimization tool for this monorepo.

- Use it to compress or summarize large code/context surfaces before deeper work.
- Treat it as an efficiency tool for exploration and token reduction.
- Do not treat it as a source of truth.
- It does not replace reading the nearest `AGENTS.md`, key docs, or the current code.

### When To Use Caveman

Use `caveman` when:

- the repo area is large and you need a quick structural overview
- a service has too many files to inspect one by one up front
- you need a compact summary before asking a larger model to reason about a subsystem
- you are revisiting a familiar area and want a fast refresher before verifying details in code
- you want to reduce repeated token spend on directory maps, boilerplate, or long unchanged files

Good candidates in this repo:

- `transaction-service` FSM and payout areas
- `userdata-api` KYC/KYB and auth-adjacent areas
- `account-service` bank/wallet/partner-integration areas
- `connector-service` payment, refund, OAuth, and queue modules
- large frontend surfaces in `web-app`, `admin-app`, and `mobile-app`

### When Not To Use Caveman

Do not use `caveman` as a substitute for direct inspection when:

- changing auth, permissions, payouts, refunds, balances, KYC/KYB, or migrations
- validating exact behavior, signatures, scopes, config keys, or API contracts
- reviewing code for correctness or security-sensitive regressions
- preparing edits in a high-risk area where precise local details matter
- the relevant code is already small enough to read directly

Avoid relying on `caveman` output alone for:

- line-accurate reasoning
- exact config values
- migration semantics
- security decisions
- tests or release validation

### How Caveman Reduces Token Usage

`caveman` helps reduce token usage by:

- collapsing large file trees into compact structural summaries
- reducing repeated re-reading of stable boilerplate
- surfacing likely-relevant modules before full file inspection
- letting agents fetch detailed code only for the narrowed target area
- making cross-service orientation cheaper before deep analysis

The intended pattern is:

1. Use `caveman` for a compact map
2. Narrow to the real files that matter
3. Read those files directly
4. Make decisions from the live code and docs

That keeps token usage lower without sacrificing correctness.

### Caveman Limits

Remember:

- `caveman` is an optimization tool, not documentation
- `caveman` is an aid, not architectural authority
- project docs and code still define the real behavior
- if `caveman` and the code disagree, trust the code
- if `caveman` and `AGENTS.md` disagree, verify both and update docs if needed

## Claude Memory

`claude-mem` fits between quick local context gathering and code changes.

- Use it to retain durable project knowledge that would otherwise need to be rediscovered across sessions.
- Treat it as a shared long-term memory layer, not as a replacement for reading code or verifying current behavior.
- The normal flow is:
  1. Read this root `AGENTS.md`
  2. Read the nearest project `AGENTS.md` or `README.md`
  3. Consult `claude-mem` for prior decisions, sharp edges, and known risks
  4. Inspect the current code before making changes
  5. Update `claude-mem` with durable learnings after the task

## Setup Instructions

Set up `claude-mem` from the repository root so memory is shared across the whole monorepo.

1. Install `claude-mem` using your normal workstation setup.
2. Open a shell in `C:\Users\Lenovo\Documents\project\backend`.
3. Initialize or link `claude-mem` for this repository.
4. Configure the repo root as the project boundary so memories cover all top-level services and apps.
5. If `claude-mem` supports a project note or description, label this repo as:
   `the project multi-project monorepo: fintech services, admin, web, mobile, integrations`
6. Keep memory storage outside committed app secrets and do not store credentials, tokens, or raw customer data in memory.

Recommended scope for this repo:

- Project root: `C:\Users\Lenovo\Documents\project\backend`
- Primary subprojects:
  - `account-service`
  - `authentication-api`
  - `couponcode-service`
  - `notification-service`
  - `transaction-service`
  - `userdata-api`
  - `connector-service`
  - `admin-app`
  - `web-app`
  - `mobile-app`

## What To Capture

Capture memories that are durable, high-signal, and likely to matter again:

- Architecture facts that are easy to forget:
  - service boundaries
  - ownership of critical flows
  - where auth, payouts, FSMs, jobs, and migrations live
- Repo conventions:
  - repeated directory structure patterns
  - config loading conventions
  - deployment conventions
  - shared testing patterns
- High-risk areas and safety rules:
  - auth and permission boundaries
  - money movement, payout, refund, and balance logic
  - state machine transition rules
  - background job behavior and retry semantics
  - schema migration practices
- Important implementation decisions:
  - why a pattern exists
  - what must stay consistent across services
  - known compatibility constraints between services
- Known footguns:
  - files that often break other systems
  - flows that require coordinated multi-service updates
  - places where stale config or retries can cause duplicate effects
- Verified operational knowledge:
  - which commands are the right ones per project
  - where generated files come from
  - what must be tested after certain classes of changes

## What Not To Capture

Do not store:

- Secrets, private keys, service-account JSON, tokens, passwords, or connection strings
- Raw PII, financial account details, biometric material, or customer records
- Temporary debugging notes that are only useful for one session
- Assumptions that were not verified in code

## When To Consult Memory

Consult `claude-mem` at the start of work when:

- entering an unfamiliar service
- touching auth, permissions, payments, payouts, refunds, KYC/KYB, FSMs, jobs, or migrations
- making cross-service changes
- revisiting an area with known regressions or sharp edges
- preparing a refactor and needing prior architectural rationale

Consult it again before finishing when:

- deciding whether a learning is durable enough to save
- confirming whether the task changed a known convention
- recording new risks, invariants, or coordination notes for future agents

## Memory Quality Bar

Only save memories that would help a future agent move faster or avoid breaking something important.

Good memories are:

- specific
- durable
- action-guiding
- verified against the current codebase

If a note would be better expressed as a code comment, test, or permanent doc change, prefer that over memory alone.

<!-- gitnexus:start -->
# GitNexus — Code Intelligence

This project is indexed by GitNexus as **agentic-meta** (90 symbols, 77 relationships, 0 execution flows). Use the GitNexus MCP tools to understand code, assess impact, and navigate safely.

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
| `gitnexus://repo/agentic-meta/context` | Codebase overview, check index freshness |
| `gitnexus://repo/agentic-meta/clusters` | All functional areas |
| `gitnexus://repo/agentic-meta/processes` | All execution flows |
| `gitnexus://repo/agentic-meta/process/{name}` | Step-by-step execution trace |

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

<<<END>>>

<<<FILE .claude/README.md>>>
# Claude Configuration

This directory contains repository-local Claude support material.

## Structure

- `project-config.md`
  - monorepo build and test command matrix
  - environment and safety reminders
  - reviewer harness preference
  - default model tier mapping
- `gitnexus.md`
  - GitNexus indexing, MCP, and workflow usage for graph search, blast radius, and change detection
- `agents/`
  - reusable role and routing docs
- `context/`
  - human-readable repository reference docs
- `standards/`
  - language and framework standards
- `hooks/`
  - repo-specific preflight hook guidance

## Operating Rule

Use this folder as operational support.

- `AGENTS.md` is the root behavior and boundary guide.
- nearest local `AGENTS.md` overrides root behavior for that service or app.
- `.claude/project-config.md` is the fast operational reference for commands, model tiers, and review routing.
- `.claude/gitnexus.md` is the fast operational reference for GitNexus setup and usage.

<<<END>>>

<<<FILE .claude/settings.json>>>
{
  "hooks": {},
  "enabledPlugins": {
    "superpowers@claude-plugins-official": true
  },
  "statusLine": {
    "type": "command",
    "command": "~/.claude/statusline.sh"
  }
}

<<<END>>>

<<<FILE .claude/settings.local.json>>>
{
  "permissions": {
    "allow": [
      "Bash(git *)",
      "Bash(ls *)",
      "Bash(cat *)",
      "Bash(head *)",
      "Bash(tail *)",
      "Bash(find *)",
      "Bash(grep *)",
      "Bash(xargs grep *)",
      "Bash(grep -E *)",
      "Bash(grep -v *)",
      "Bash(grep -r *)",
      "Bash(grep -l *)",
      "Bash(grep -n *)",
      "Bash(grep -i *)",
      "Bash(grep -c *)",
      "Bash(grep -o *)",
      "Bash(wc *)",
      "Bash(echo *)",
      "Bash(pwd)",
      "Bash(which *)",
      "Bash(node *)",
      "Bash(npm run lint)",
      "Bash(npm run build)",
      "Bash(npm run type-check)",
      "Bash(npm run check)",
      "Bash(npm run format:check)",
      "Bash(npm test)",
      "Bash(npm run test*)",
      "Bash(npx gitnexus *)",
      "Bash(npx claude-mem *)",
      "Bash(flutter analyze)",
      "Bash(flutter test)",
      "Bash(./gradlew test)",
      "Bash(./gradlew build)",
      "Bash(./gradlew check)",
      "Bash(./gradlew dependencies)",
      "Bash(GITNEXUS_NO_GITIGNORE=1 npx gitnexus analyze --skills --skip-agents-md -f)",
      "Skill(update-config)",
      "Skill(update-config:*)",
      "Bash(codex --version)"
    ]
  },
  "enabledMcpjsonServers": [
    "gitnexus"
  ],
  "hooks": {
    "SessionStart": [
      {
        "hooks": [
          {
            "type": "command",
            "command": "echo '{\"systemMessage\": \"WORKFLOW: For non-trivial implementation tasks, invoke superpowers:writing-plans BEFORE writing code. When executing a plan, use superpowers:subagent-driven-development (preferred) or superpowers:executing-plans. These skills are not optional.\"}'",
            "shell": "bash",
            "statusMessage": "Loading workflow reminders..."
          }
        ]
      }
    ],
    "UserPromptSubmit": [
      {
        "hooks": [
          {
            "type": "command",
            "command": "grep -qiE '\\b(implement|build|create|add|fix|refactor|update|develop|migrate|feature)\\b' && echo '{\"hookSpecificOutput\":{\"hookEventName\":\"UserPromptSubmit\",\"additionalContext\":\"SKILL GATE: Implementation task detected. You MUST invoke superpowers:writing-plans before writing code. Do not skip the planning step for non-trivial work.\"}}' || true",
            "shell": "bash"
          }
        ]
      }
    ]
  },
  "enableAllProjectMcpServers": true
}

<<<END>>>

<<<FILE .claude/statusline.sh>>>
#!/bin/bash
input=$(cat)

# 1. Context Window Usage
ctx_pct=$(echo "$input" | jq -r '.context_window.used_percentage // 0')
ctx_used=$(echo "$input" | jq -r '.context_window.total_input_tokens + .context_window.total_output_tokens // 0')
ctx_max=$(echo "$input" | jq -r '.context_window.context_window_size // 0')

# 2. Model Info
model_name=$(echo "$input" | jq -r '.model.display_name // "Unknown Model"')

# 3. Cost Estimation
cost=$(echo "$input" | jq -r '.cost.total_cost_usd // 0')

# 4. Rate Limits
rate_5h=$(echo "$input" | jq -r '.rate_limits.five_hour.used_percentage // 0')
rate_7d=$(echo "$input" | jq -r '.rate_limits.seven_day.used_percentage // 0')

# 5. Project & Branch
project_dir=$(echo "$input" | jq -r '.workspace.project_dir')
if [ -d "$project_dir/.git" ]; then
    project_name=$(basename "$project_dir")
    branch_name=$(cd "$project_dir" && git branch --show-current 2>/dev/null)
else
    project_name="No Project"
    branch_name="No Branch"
fi

# Print out a 3-line status format
echo "🤖 Model: $model_name | 📁 Project: $project_name [$branch_name]"
echo "🧠 Context Window: ${ctx_pct}% used (${ctx_used}/${ctx_max} tokens)"
echo "💰 Session Cost: \$${cost} | ⏳ Rate Limits: 5h (${rate_5h}%) / 7d (${rate_7d}%)"
<<<END>>>

<<<FILE .claude/gitnexus.md>>>
# GitNexus Integration

GitNexus is integrated in this repo as a code-intelligence layer for:

- graph search
- blast radius analysis
- change detection

It is not the source of truth for policy, standards, or service ownership.

Use it to understand the code graph faster.
Use `AGENTS.md`, local `AGENTS.md`, `.claude/context/`, `.claude/standards/`, and `.vibe/GUARDS.md` to decide what is allowed and correct.

## Phase 1: Index And MCP

Run from the monorepo root:

```bash
GITNEXUS_NO_GITIGNORE=1 npx gitnexus analyze --skills --skip-agents-md
```

Why this command:

- `GITNEXUS_NO_GITIGNORE=1`
  - bypasses `.gitignore` so GitNexus scans all service directories (each is a separate git repo and gitignored from the orchestrator root)
- `--skills`
  - lets GitNexus generate repository-aware helper skills
- `--skip-agents-md`
  - preserves this repo's curated `AGENTS.md` and `CLAUDE.md`

Add `--embeddings` to enable semantic search (slower; off by default).

Project-scoped MCP configs are committed at:

- [`.codex/config.toml`](</C:/Users/Lenovo/Documents/workspace/.codex/config.toml>)
- [`.mcp.json`](</C:/Users/Lenovo/Documents/workspace/.mcp.json>) for Claude Code project-local MCP config on Windows

Because GitNexus is now installed locally in this repo, both configs point to the local binary:

```toml
[mcp_servers.gitnexus]
command = "cmd"
args = ["/c", ".\\node_modules\\.bin\\gitnexus.cmd", "mcp"]
```

This repo also includes a Claude Code project-local MCP config:

```json
{
  "mcpServers": {
    "gitnexus": {
      "command": "cmd",
      "args": ["/c", ".\\node_modules\\.bin\\gitnexus.cmd", "mcp"]
    }
  }
}
```

If you prefer global Claude Code setup instead of project-local config, GitNexus documents this Windows command:

```bash
claude mcp add gitnexus -- cmd /c npx -y gitnexus@latest mcp
```

The repo-local configs are preferred here because they avoid repeated package resolution and use the installed repo-local binary directly.

## Phase 2: Operational Use

Use GitNexus for repo understanding and risk analysis, especially in:

- `authentication-api`
- `transaction-service`
- `userdata-api`
- `account-service`
- `connector-service`

Recommended usage pattern:

1. `query`
   - start broad when you need to find the relevant process or symbol cluster
2. `context`
   - inspect the 360-degree symbol view before changing shared logic
3. `impact`
   - check blast radius before editing contracts, auth, queues, jobs, or payment flows
4. `detect_changes`
   - use after implementation and before review to understand affected processes and risk

## What GitNexus Should Be Used For Here

- tracing call chains and process flow
- finding upstream and downstream dependencies
- identifying hidden coupling before edits
- checking blast radius of DTO, state-machine, auth, and provider changes
- mapping changed lines to affected processes during review

## What GitNexus Should Not Replace

- local `AGENTS.md`
- `.vibe/GUARDS.md`
- `.claude/context/`
- `.claude/standards/`
- exact code reading in high-risk flows
- tests, rollout planning, and reviewer judgment

## Phase 3: Hooks

If you use Claude Code locally, GitNexus can register Claude hooks as part of `gitnexus analyze`.

For this repo, treat those hooks as optional local runtime helpers only.

Acceptable hook behavior:

- nudge the operator toward the relevant symbols or processes before edits
- surface GitNexus context during review or change analysis
- refresh index state after meaningful code changes

Unacceptable hook behavior:

- rewriting or replacing this repo's `AGENTS.md`
- overriding local service rules
- replacing review judgment with graph output
- turning repo policy into generated defaults

## Repo-Specific Guidance

Use GitNexus early in these scenarios:

- auth or permission changes
- payouts, refunds, balances, or transaction FSM changes
- migrations and backfills
- Kafka, queue, scheduler, and webhook changes
- external provider adapter or status-mapping changes
- cross-service contract work

Good review sequence:

1. read user story and local rules
2. use `query` or `context` to locate the real process
3. implement
4. run local tests and validation
5. run `detect_changes`
6. run `impact` on key shared symbols if risk is non-trivial
7. send to independent reviewer harness or reviewer role

## Notes

- This repo is a monorepo, so start with one root analysis rather than multiple disconnected indexes.
- If the services are ever split into separate repos, GitNexus group features become the right next step for cross-repo contract tracking.

<<<END>>>

<<<FILE .claude/context/README.md>>>
# context

Root context for the this monorepo.

Suggested usage:

- Start with `repo-overview.md`
- Use `agentic-framework-flow.md` when you need to explain how request intake, routing, implementation, escalation, and review fit together
- Use `repomix/repo-index.md` for a generated map of the repo shape
- Then read the relevant file under `services/`
- Use `repomix/services/<service>.md` when you need a generated code-and-config pack for a specific project
- Use `api-catalogs/` for endpoint-level summaries
- Use `data-models/` for shared entity and schema notes
- Use `integrations/` for high-risk external provider, queue, webhook, and analytics guidance

This root `.claude/context` complements, but does not replace, service-local `.context/` folders that already exist inside individual projects.

Repomix artifacts live under `.claude/context/repomix/` and are intended to support writing or refreshing the human-readable docs in this folder.

<<<END>>>

<<<FILE .claude/context/agentic-framework-flow.md>>>
# Agentic Framework Flow

This diagram explains how the agent framework in this monorepo is intended to work from request intake through implementation and review.

## Main Flow

```mermaid
flowchart TD
    A["User request arrives"] --> B["Read task-specific constraints<br/>and root AGENTS.md"]
    B --> C{"Is this tiny,<br/>mechanical, and low risk?"}

    C -- "Yes" --> D["Proceed directly with local execution"]
    C -- "No" --> E["Project Manager intake"]

    E --> E1["Create planning packet:<br/>user story, business value,<br/>acceptance criteria, impacted services,<br/>risks, implementation tier,<br/>reviewer path"]
    E1 --> F["Read nearest service AGENTS.md<br/>and applicable standards"]

    D --> F
    F --> G{"Choose implementation tier<br/>using routing rules"}

    G --> J["Junior implementer<br/>small, local, low-risk change"]
    G --> K["Mid implementer<br/>moderate, bounded single-service work"]
    G --> L["Lead engineer<br/>high-risk, cross-module, contract-sensitive work"]
    G --> M["Architect involvement<br/>boundary, migration, or policy shaping"]

    J --> N["Use stack-specific guidance<br/>for the owned code area"]
    K --> N
    L --> N
    M --> N

    N --> O["Implement in the service or app<br/>that owns the behavior"]
    O --> P{"Does scope or risk grow<br/>during implementation?"}

    P -- "Yes" --> Q["Escalate upward:<br/>junior -> mid -> lead -> architect"]
    Q --> G
    P -- "No" --> R["Run tests, verify contracts,<br/>and check rollout risk"]

    R --> S{"Select review path"}
    S --> T["Prefer review in a different harness<br/>than the coding harness"]
    T --> U{"Alternative harness available?"}

    U -- "Yes" --> V["Independent review"]
    U -- "No" --> W["Use separate reviewer role/sub-agent"]

    V --> X["Reviewer checks:<br/>correctness, guards, standards,<br/>regression risk, tests,<br/>rollout and contract safety"]
    W --> X

    X --> Y{"Findings?"}
    Y -- "Yes" --> Z["Fix issues or escalate if needed"]
    Z --> O
    Y -- "No" --> AA["Ready for delivery"]
```

## Decision Logic Behind The Flow

- `task-specific constraints` always win first.
- The `nearest service AGENTS.md` overrides repo-level defaults for the area being changed.
- Root `AGENTS.md` defines the shared monorepo workflow and safety rules.
- Framework and language standards fill in implementation defaults.
- Routing biases upward for auth, payments, migrations, queues, webhooks, integrations, and cross-service contract changes.

## Reviewer Independence Rule

```mermaid
flowchart LR
    A["Implementation happens in one harness"] --> B{"Different harness available?"}
    B -- "Yes" --> C["Review there first"]
    B -- "No" --> D["Use separate reviewer sub-agent"]
    C --> E["Return findings first"]
    D --> E
```

## How To Explain It In One Sentence

The framework is designed to turn a user request into a scoped plan, route it to the right implementation tier, force escalation when risk grows, and finish with an intentionally independent review before delivery.

<<<END>>>

<<<FILE .claude/commands/README.md>>>
# Commands

Repository-local Claude commands live here.

Each command does one thing. Build pipeline is feature-versioned: `.vibe/builds/<feature-slug>/v<N>/`. Every command ends with a **human gate** — the next phase never auto-runs.

## Build Pipeline

Run in order. Each step waits for explicit user approval before the next.

1. `/build-init <feature-slug> [<TICKET>] <requirement>` — create `.vibe/builds/<slug>/v<N>/`, create or check out the working branch (never on a forbidden branch), refresh GitNexus, write `USER_STORY.md` + `GOAL.md` via a `sonnet` PM sub-agent.
2. `/build-plan [<feature-slug>]` — dispatch `architect` (opus). Writes `PLAN.md` + `TASKS.md` with difficulty, role, model, parallel groups with disjoint files, verify commands per stack, branching strategy. Asks user for parallel cap if proposed groups exceed default `4`.
3. `/build-execute [<feature-slug>]` — dispatch implementer sub-agents per task (haiku/sonnet/opus). Each sub-agent updates `TASKS.md` status before and after. After each task: run stack build+test, then dispatch reviewer per `.claude/agents/rules/review-routing-rules.md`. Pause after each wave.
4. `/build-review [<feature-slug>]` — refresh GitNexus, then run a final cross-cutting review per `.claude/agents/rules/review-routing-rules.md`. Gates commit.
5. `/build-commit [<feature-slug>]` — each project (`account-service`, `web-app`, ...) is its own git repo with its own GitHub remote. Commits per nested repo that changed, plus one in the meta repo for the agentic root. Untouched repos get no commit. Lazily creates the feature branch in each project repo. Forbidden-branch hard stop per repo. Secret scan per repo. Commits are subject-only — no body, no `Co-Authored-By` (or any) trailer, no AI attribution (lone exception: a required `BREAKING CHANGE:` footer).
6. `/build-pr [<feature-slug>] [--draft]` — opens one PR per nested repo that received commits. Untouched repos get no PR. Uses each repo's `.github/pull_request_template.md` when present, fallback otherwise. Cross-links every PR in every other PR body. Auto-draft when reviewer flagged any non-blocking findings. No AI attribution in commits or PR body.
7. `/build-recap [<feature-slug>]` — refresh GitNexus, finalize `RECAP.md`, and update `.claude/context/builds/<slug>.md` so `v<N+1>` and other future builds can reference this work.

Utility commands (use any time, no fixed sequence):

- `/build-status [<slug>]` — pure read. Print active build, all builds, per-task status, current wave, blockers.
- `/build-switch <slug>|list` — set `.vibe/builds/.active`. `list` enumerates all slugs.
- `/build-abort [<slug>] [--revert-branch] [reason: <text>]` — mark build aborted, optionally stash + check out base. Never destructive.
- `/build-replan [<slug>] reason: <text>` — architect (opus) revises `PLAN.md`+`TASKS.md` without bumping the version folder. Done tasks frozen.
- `/build-doc <slug> <task-id>` — haiku sub-agent writes the per-task implementation doc at `.vibe/builds/<slug>/v<N>/docs/T<id>.md` (ticket header + AC pass/fail + tech body). Read-only on sources; only writes the doc + `docs/INDEX.md`.

Reference:

- `/build-help` — print every build command and the sequence to run them. No side effects.

## Active Build Pointer

`/build-init` writes the slug to `.vibe/builds/.active`. Other commands default to this when no slug arg is given. `/build-switch` changes it; `/build-recap` clears it on completion.

## Forbidden Branches (Hard Stop)

`/build-commit` and `/build-pr` refuse to operate on:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

`/build-init` creates a feature branch off the current branch so the build never has to deal with this.

## Folder Layout

```
.vibe/builds/
  <feature-slug>/
    v1/
      USER_STORY.md GOAL.md PLAN.md TASKS.md RECAP.md
      tasks/
        T1.status.md   # owned by the sub-agent that ran T1
        T2.status.md
        ...
    v2/...
```

Each `v<N>` is one attempt at the feature. Re-running `/build-init` on the same slug bumps the version so prior attempts stay intact.

`TASKS.md` is the architect's plan (read-only after `/build-plan`). Per-task state lives in `tasks/T<id>.status.md` so concurrent sub-agents don't race on a shared file.

## Context Layout

```
.claude/context/builds/
  INDEX.md                  # one line per build, status + branch + date
  <feature-slug>.md         # canonical reference for v<N+1> and related work
```

## Parallel Cap

`/build-plan` proposes parallel waves. Default cap = `4` concurrent sub-agents per wave. If the plan needs more, the command pauses and asks the user to choose the cap (4 / 6 / 8 / custom).

## Routing References

- `.claude/agents/rules/routing-rules.md` — work tier selection (junior / mid / lead / architect)
- `.claude/agents/rules/review-routing-rules.md` — reviewer harness selection
- `.claude/agents/roles/` — role definitions (architect, lead, mid, junior, reviewer, project-manager)
- `.claude/standards/languages/git.md` — commit and PR title style (used by `/build-commit` and `/build-pr`)

<<<END>>>

<<<FILE .claude/commands/build-init.md>>>
# /build-init - Initialize Build For A Feature

## Action

Create a versioned build folder at `.vibe/builds/<feature-slug>/v<N>/`, create the working branch, refresh code intelligence, and produce `USER_STORY.md` and `GOAL.md` for the requirement.

## Required Input

`$ARGUMENTS` format: `<feature-slug> [<TICKET>] <requirement-text>`

- `<feature-slug>` is short kebab-case (e.g. `beneficiary-detection`, `sncl-expiry`). **First token.**
- `<TICKET>` is optional. If the second token matches `^[A-Z][A-Z0-9]+-\d+` (e.g. `PROJ-123`), treat it as the ticket. Otherwise it's part of the requirement.
- `<requirement-text>` is the rest of `$ARGUMENTS`.

If `<feature-slug>` is missing, stop and ask the user.

## Steps

1. Parse `$ARGUMENTS` into `<feature-slug>`, optional `<TICKET>`, and `<requirement-text>`.
2. Resolve target folder `.vibe/builds/<feature-slug>/`:
   - if it does not exist, create it and pick `v1`
   - if it exists, find the highest `v<N>` and use `v<N+1>`
3. Create the build folder `.vibe/builds/<feature-slug>/<version>/` and these files if missing:
   - `USER_STORY.md`
   - `GOAL.md`
   - `PLAN.md` (placeholder, filled by `/build-plan`)
   - `TASKS.md` (placeholder)
   - `RECAP.md` (placeholder)
4. **Base every project repo off fresh `staging`, then switch to the feature branch.**

   - **Target branch name** (used identically in the meta repo and every project repo):
     - if `<TICKET>` was provided → the bare ticket `<TICKET>` (e.g. `GSB2-115`)
     - else → `feature/<feature-slug>`
   - forbidden source branches to commit on (applies to every repo, enforced again at commit time): `main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`. The target branch must not resolve to a forbidden name — stop if it does.

   - **Per project repo** (`account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, `userdata-api`, `connector-service`, `web-app`, `admin-app`, `mobile-app`) — each is an independent git repo with its own `origin`. For each in turn:
     1. **Dirty-tree guard (hard skip):** run `git -C <project> status --porcelain`. If non-empty, **do not touch this repo** — warn the user (`<project>: uncommitted changes, skipping staging reset; resolve manually`) and move on. Never clobber working changes.
     2. `git -C <project> fetch origin staging`
     3. If the repo has no `staging` branch (local or `origin/staging`), warn (`<project>: no staging branch, skipped`) and move on — do not invent one.
     4. `git -C <project> checkout staging`
     5. `git -C <project> pull --ff-only origin staging` (fast-forward only; if it cannot fast-forward, warn and leave staging as-is rather than creating a merge commit)
     6. Switch to the target branch off the updated staging:
        - if `<target-branch>` already exists in that repo → `git -C <project> checkout <target-branch>`
        - else → `git -C <project> checkout -b <target-branch>` (branches off the just-pulled `staging`)
     7. Report the resulting branch per repo.

   - **Meta repo (`agentic-meta`):** its base is its own default branch (`main`), not `staging`. If the current branch is forbidden, `git checkout -b <target-branch>`; if `<target-branch>` already exists, check it out instead. (Do not run the staging flow against the meta repo.)

   - Summarize at the end: which repos were moved to `<target-branch>`, which were skipped (dirty or no-staging), and the meta-repo branch.
5. **Refresh code intelligence**:
   - run `npx gitnexus analyze` (background or foreground; report failure but do not block)
   - update `.claude/context/builds/<feature-slug>.md` with: build slug, current version, branch name, ticket, raw requirement, init timestamp
   - if `.claude/context/builds/` does not exist, create it
   - **set the active-build pointer**: write `<feature-slug>` to `.vibe/builds/.active` so subsequent commands default to this build
6. Write the raw requirement into `USER_STORY.md` under a `Raw Request` section.
7. Dispatch a sub-agent with `model=sonnet` acting as `project-manager`:
   - read `AGENTS.md`, `.claude/agents/roles/project-manager.md`, nearest local `AGENTS.md` once the impacted area is known
   - fill `USER_STORY.md` with: user story, business value, acceptance criteria, impacted services, risks, recommended implementation tier, recommended reviewer path
   - fill `GOAL.md` with: problem statement, target outcome, in-scope items, out-of-scope items, success signal
   - do not write a plan or tasks here
8. Keep existing file content if the folder already exists and the user did not request a reset.

## Folder Layout

```
.vibe/builds/
  <feature-slug>/
    v1/
      USER_STORY.md
      GOAL.md
      PLAN.md
      TASKS.md
      RECAP.md
    v2/...
```

Each `v<N>` is one attempt at the feature. Re-running `/build-init` on the same slug bumps the version so prior attempts stay intact.

## Human Gate (Required At End)

When the PM sub-agent returns, **stop and ask the user**:

> `USER_STORY.md` and `GOAL.md` are written for `<feature-slug>` v<N> on branch `<branch>`. Please review both files. Do you want to proceed to `/build-plan`, or revise?

Do not auto-run `/build-plan`. Wait for explicit user approval.

## Output

Return:

- feature slug, version, target branch name
- ticket (if any)
- **per-repo branch summary**: which project repos were re-based off fresh `staging` and switched to `<target-branch>`, which were skipped (dirty tree or no `staging` branch), and the meta-repo branch
- folder and files created
- gitnexus refresh status
- recommended implementation tier
- recommended reviewer path
- **next command to run (after user approval):** `/build-plan <feature-slug>`

<<<END>>>

<<<FILE .claude/commands/build-plan.md>>>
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

<<<END>>>

<<<FILE .claude/commands/build-execute.md>>>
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

<<<END>>>

<<<FILE .claude/commands/build-review.md>>>
# /build-review - Final Review Of The Build

## Action

Run a build-level review across all completed tasks using `.claude/agents/rules/review-routing-rules.md`. This is separate from the per-task review inside `/build-execute` and focuses on cross-cutting concerns (integration, contracts, rollout). Gates `/build-commit`.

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
   - pick the reviewer with the strongest stack fit for the changed area (Spring vs Next.js vs Flutter etc.)
   - for auth, payments, migrations, queues, webhooks, or cross-service changes, always pick the strongest available alternative harness before falling back
7. The reviewer focuses on **cross-cutting concerns** (per-task review already happened in execute):
   - end-to-end correctness against `USER_STORY.md` acceptance criteria
   - project guards (`.vibe/GUARDS.md`, root and local `AGENTS.md`)
   - language standards under `.claude/standards/languages/`
   - framework standards under `.claude/standards/frameworks/`
   - integration risk across changed services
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
- payouts, refunds, balances, transaction state
- schema migrations and data backfills
- queues, Kafka, schedulers, webhooks
- external integrations
- cross-service contracts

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

<<<END>>>

<<<FILE .claude/commands/build-commit.md>>>
# /build-commit - Commit The Build (Per Nested Repo + Agentic Root)

## Action

Each project under this monorepo is its own git repository with its own GitHub remote (`account-service`, `web-app`, etc.). The repo root (`agentic-meta`) is also its own git repo and holds the agentic setup (`.claude/`, `.vibe/`, root configs).

This command commits per project repo that changed, **plus** one commit in the meta repo for the agentic root if it changed. Untouched repos are not touched.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional, defaults to `.vibe/builds/.active` → latest active build).

## Preconditions

- `/build-review` ran and approved, or findings explicitly accepted
- working tree contains the build's changes (in any of the nested repos or the meta repo)
- no secrets in any of the diffs

## Repository Layout

- **Meta repo** (`agentic-meta`): owns `.claude/**`, `.vibe/**`, `AGENTS.md`, `CLAUDE.md`, root configs
- **Project repos** (each a full git repo with its own `origin`):
  - Spring services: `account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, `userdata-api`
  - TypeScript: `connector-service`, `web-app`, `admin-app`
  - Mobile: `mobile-app`

There are no submodules. Each repo's history is independent.

## Forbidden Branches — Hard Stop (Per Repo)

In **every** repo touched (meta or project), the current branch **must not** be:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

If a project repo is currently on a forbidden branch when this command needs to commit there, the command will create a new feature branch off the current branch using the same name as the meta-repo feature branch. The user is told before this happens.

## Target Branch Naming

The build uses the **same branch name across all touched repos** so cross-repo coordination is easy to find.

- meta-repo branch was set by `/build-init` (e.g. `PROJ-123-beneficiary-detection` or `feature/beneficiary-detection`)
- `<target-branch>` = the meta repo's current branch name
- each project repo touched will be moved to `<target-branch>` (created if missing) before committing

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Confirm meta-repo current branch is not in the forbidden list. Stop if forbidden.
3. Capture `<target-branch>` = `git -C <repo-root> branch --show-current`.
4. Read context: `USER_STORY.md`, `RECAP.md`, `TASKS.md`.
5. **Empty-diff guard across all repos**:
   - run `git -C <repo-root> status --porcelain` (meta)
   - run `git -C <repo-root>/<project> status --porcelain` for every project dir listed above
   - if every output is empty, stop and tell the user there is nothing to commit
6. **Pre-stage secret scan across all repos — hard stop on any hit**:
   - filename block list (applied to every changed path in every repo): `.env`, `.env.*` (except `.env.example`), `*.pem`, `*.p12`, `*.pfx`, `*.keystore`, `*.jks`, `*.key`, `id_rsa`, `id_dsa`, `id_ecdsa`, `id_ed25519`, `credentials.json`, `service-account*.json`, `*.kdbx`, `secrets.yml`, `secrets.yaml`
   - content scan in each repo:
     ```
     git -C <repo> diff HEAD | grep -iE \
       '(api[_-]?key|secret[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret|password\s*[:=]|passwd\s*[:=]|aws[_-]?(access|secret)|bearer\s+[A-Za-z0-9._-]{20,}|BEGIN [A-Z ]*PRIVATE KEY|sk_live_|pk_live_|xox[abpr]-|ghp_|gho_|github_pat_)'
     ```
   - if any hit in any repo, stop and surface matches with the repo path
   - if `gitleaks` is installed, run `gitleaks protect --no-banner` in each repo
7. **Partition the change set into commit groups**:
   - one group per **nested repo** that has changes: scope = repo's directory name (`account-service`, `web-app`, ...)
   - one group for the **meta repo** if it has changes outside any project dir (i.e. `.claude/**`, `.vibe/**`, root files): scope = `agentic`
   - if a project repo has no changes, it gets no commit
   - recommended commit order:
     1. backend services (alphabetical)
     2. shared TypeScript (`connector-service`)
     3. frontend apps (alphabetical)
     4. mobile (`mobile-app`)
     5. meta `agentic` last
8. **Human gate before committing** — show the user the plan:

   > About to create N commits across N repos on branch `<target-branch>`:
   >   1. account-service: 4 files (in account-service/.git)
   >   2. web-app: 6 files (in web-app/.git)
   >   3. agentic: 3 files (in meta repo)
   > Proceed?

   Wait for approval. The user may skip a group, merge two groups, or abort.
9. For each project group in order:
   - check the project repo's current branch (`git -C <project> branch --show-current`)
   - if current branch is `<target-branch>` → stay
   - else if `<target-branch>` already exists in that repo → check it out (`git -C <project> checkout <target-branch>`)
   - else → tell the user: "creating `<target-branch>` in `<project>` from current branch `<X>`" and create it (`git -C <project> checkout -b <target-branch>`); refuse if `<target-branch>` resolves to a forbidden name
   - re-run the secret scan inside the project repo on the staged diff
   - dispatch a sub-agent with `model=haiku`:
     - read `.claude/standards/languages/git.md` — **source of truth**
     - stage **only** the group's files by explicit path inside the project repo (`git -C <project> add <relative paths>`)
     - never use `git add -A`, `git add .`, or `git add <dir>`
     - re-run content scan against the staged diff before committing
     - draft subject per `git.md`:
       - ticketed branch → `<TICKET> (<type>)(<scope>): <desc>` where scope = project dir name
       - non-ticket → `<type>(<scope>): <desc>`
     - subject ≤72 chars, imperative, no period
     - **subject-only**: no body, no `Co-Authored-By` (or any) trailer — the lone exception is a required `BREAKING CHANGE:` footer
     - commit subject-only (`git -C <project> commit -m "<subject>"`)
   - verify with `git -C <project> log -1 --stat`
10. After all project groups, if the `agentic` group is non-empty:
    - confirm meta-repo current branch is `<target-branch>` (it should be, since step 2 captured it from meta)
    - dispatch a sub-agent with `model=haiku` to commit in the meta repo:
      - stage only the agentic group's files by explicit path
      - draft subject with scope = `agentic`
      - commit
11. Verify every touched repo's working tree is clean (`git -C <repo> status --porcelain` empty). If anything remains, surface it to the user.

## Forbidden Content In Commits

- commits are **subject-only**: no body and no trailer of any kind (the lone exception is a required `BREAKING CHANGE:` footer)
- never add a `Co-Authored-By` trailer (including `Co-Authored-By: Claude`)
- never include `Generated with Claude`, `Created with Claude`, `🤖`, or any other AI attribution
- never amend prior commits unless the user explicitly asks
- never skip hooks (`--no-verify`, `--no-gpg-sign`)
- never push from this command — pushing is `/build-pr`'s job
- never `git add -A`, `git add .`, or `git add <dir>` in any repo — explicit paths only
- if a pre-commit hook fails on one group, fix the underlying issue and create a **new** commit for that group

## Human Gate (Required At End)

After all commits land, stop and ask the user:

> N commits landed across these repos on branch `<target-branch>`:
>   account-service@<sha1>  <subject1>
>   web-app@<sha2>      <subject2>
>   agentic-meta@<sha3>     <subject3>
> Proceed to `/build-pr`, or stop?

## Output

Return:

- ordered list of commits: repo, SHA, scope, subject, file count
- branch name
- working tree clean check per repo
- **next command to run (after user approval):** `/build-pr <feature-slug>`

<<<END>>>

<<<FILE .claude/commands/build-pr.md>>>
# /build-pr - Create Pull Requests Per Touched Repo

## Action

This monorepo is a workspace of independent git repos (each project + the meta repo). This command opens **one PR per nested *project* repo that received commits** in `/build-commit`. Untouched repos get no PR. The meta repo (`agentic-meta`) is **never** PR'd — its agentic-setup commits land directly on the target branch without a pull request. Cross-links every PR in every other PR body so reviewers can navigate the set.

## Required Input

`$ARGUMENTS` is `<feature-slug> [--draft]` (optional, defaults to `.vibe/builds/.active` → latest active build).

- `--draft` opens every PR in draft mode
- if `/build-review` produced any non-blocking findings, **default to `--draft` even without the flag**

## Preconditions

- `/build-commit` landed at least one commit in at least one repo on the target branch
- the target branch in each touched repo is not in the forbidden list
- `gh` CLI is available and authenticated for `github.com/your-org`

## Forbidden Source Branches — Hard Stop (Per Repo)

In **every** repo the command attempts to PR from, the head branch must not be:

`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`

Stop if any touched repo violates this.

## Repository Layout

- Meta repo (`agentic-meta`): GitHub repo `your-org/agentic-meta` — owns the agentic setup. **Excluded from PR creation** (committed-only, never PR'd).
- Project repos: each is `your-org/<project-name>` with `<project>/.git` and `<project>/origin`
- Per-project PR templates exist for `web-app`, `admin-app`, `mobile-app`. Backend services use the fallback below.

## Meta Repo Exclusion — Hard Rule

The meta repo `agentic-meta` is **never** opened as a PR by this command, even when it has new commits on the target branch. Its agentic-setup changes (`.claude/**`, `.vibe/**`, root configs) stay on the branch as direct commits. Every step below that enumerates "touched repos" means **project repos only** — skip `agentic-meta` in detection, the human gate, PR creation, and cross-linking.

## Steps

1. Resolve target build folder `.vibe/builds/<feature-slug>/v<latest>/`.
2. Parse `--draft` from `$ARGUMENTS`.
3. Capture `<target-branch>` = meta-repo current branch.
4. **Detect which repos have new commits on `<target-branch>`** (versus their default base):
   - for each **project repo** (NOT the meta repo `agentic-meta` — it is excluded from PRs): `git -C <repo> log <base>..HEAD --oneline` where `<base>` is the repo's default branch (typically `main`; from `PLAN.md` if architect declared a non-default base for a repo)
   - keep only repos with at least one commit
   - if no project repo has new commits → stop with "nothing to PR"
5. **Forbidden-branch check** on each touched repo. Stop on any hit.
6. **Empty-diff guard per repo**: skip repos with no commits (they get no PR).
7. **Base-branch staleness check per repo**:
   - `git -C <repo> fetch origin <base>`
   - if `origin/<base>` is ahead, warn:

     > `<repo>`: `origin/<base>` is N commits ahead of local `<base>`. Recommend rebasing before opening the PR. Continue?

   - never auto-rebase
8. Read for PR body content (shared across all PRs):
   - `USER_STORY.md` — summary and acceptance criteria
   - `GOAL.md` — outcome and scope
   - `PLAN.md` — approach, risks, rollout
   - `TASKS.md` — changes and test notes
   - `RECAP.md` — what shipped, residual risk, reviewer verdict
9. **Human gate before opening any PR**:

   > About to open PRs in these repos on branch `<target-branch>`:
   >   1. your-org/account-service (3 commits)        template: fallback
   >   2. your-org/web-app (1 commit)             template: web-app/.github/pull_request_template.md
   > (meta repo agentic-meta committed on branch, NOT PR'd)
   > Draft mode: <yes/no>. Proceed?

   Wait for approval.
10. For each touched repo, dispatch the PR flow (run sequentially so we can collect URLs and cross-link):
    - cd into the repo
    - push the branch with `-u` if it has no upstream:
      `git -C <repo> push -u origin <target-branch>`
    - locate the PR template:
      - `<repo>/.github/pull_request_template.md` if present, else fallback
    - fallback template:
      ```
      ## Summary
      <bullets from USER_STORY.md and RECAP.md scoped to this repo>

      ## Changes In This Repo
      <commits in this repo since base>

      ## Test plan
      - [ ] <bullets from TASKS.md acceptance checks for this repo>

      ## Risks & Rollout
      <bullets from PLAN.md scoped to this repo>

      ## Related PRs
      <placeholder — filled in after all PRs are opened>
      ```
    - fill template fields from the build artifacts, **scoped to this repo only** (e.g. don't list `web-app` test changes in the `account-service` PR)
    - draft the PR title per `.claude/standards/languages/git.md`:
      - ticketed branch → `<TICKET> (<type>)(<scope>): <short summary>` where scope = repo dir name
      - non-ticket → `<type>(<scope>): <short summary>`
      - keep under 70 chars
    - decide draft mode:
      - `--draft` flag → draft
      - reviewer flagged non-blocking findings → draft
      - else → ready-for-review
    - run from inside the repo dir:
      ```
      gh pr create [--draft] --title "<title>" --body "$(cat <<'EOF' ... EOF)"
      ```
      `gh` infers the GitHub repo from `<repo>/.git/config` remote
    - capture the PR URL
11. **Cross-link pass** — after all PRs are open:
    - for each PR, edit its body to replace the `Related PRs` placeholder with the full list of sibling PR URLs (project PRs only — there is no meta-repo PR)
    - use `gh pr edit <number> --body "..."` from inside the right repo
12. Append a `## Pull Requests` section to `RECAP.md` listing every PR URL.

## Forbidden Content In Any PR Title Or Body

- never include any AI attribution — no `Co-Authored-By: Claude`, `Generated with Claude`, `Created with Claude`, or `🤖 Generated` in the PR title or body
- never modify a PR template's structure beyond filling its fields
- never open a PR if `/build-review` has unresolved blocking findings

## Human Gate (Required At End)

After all PRs open, stop and ask the user:

> N PRs opened on branch `<target-branch>`:
>   <url1>  your-org/account-service  (draft: yes/no)
>   <url2>  your-org/web-app      (draft: yes/no)
> (meta repo agentic-meta committed on branch, not PR'd)
> Cross-links populated. Proceed to `/build-recap`, or stop?

## Output

Return:

- list of PRs: repo, URL, title, draft mode, template path, commit count
- branch name across repos
- cross-link status
- **next command to run (after user approval):** `/build-recap <feature-slug>`

<<<END>>>

<<<FILE .claude/commands/build-recap.md>>>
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
   - `Affected Services / Apps` — pulled from `TASKS.md`
   - link back to `.vibe/builds/<feature-slug>/v<latest>/RECAP.md`
8. If `.claude/context/builds/<feature-slug>.md` already exists from `/build-init`, append the recap section rather than replacing the init metadata.
9. Append a one-line entry to `.claude/context/builds/INDEX.md` (create if missing) with: slug, version, status, date, branch, PR URL — so all builds are discoverable.
10. Clear `.vibe/builds/.active` so the user explicitly chooses the next build (or `/build-switch`).

## What This File Is For

`v<N+1>` of the same feature must read this file before planning. `/build-plan` already pulls `v<N-1>/RECAP.md`; this command guarantees the file is meaningful.

Other future builds touching the same services can grep `.claude/context/builds/INDEX.md` to find related prior work.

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

<<<END>>>

<<<FILE .claude/commands/build-status.md>>>
# /build-status - Show Current Build State

## Action

Pure read. Print the active build, all builds, and per-task status. No side effects.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (optional). If absent, show the build pointed at by `.vibe/builds/.active`. If neither is set, list all builds and stop.

## Steps

1. Read `.vibe/builds/.active` if present.
2. Determine target slug:
   - `$ARGUMENTS` if set → target
   - else `.active` content → target
   - else → no target, list all builds and exit
3. For the target slug:
   - list versions (`v1`, `v2`, ...) and which is latest
   - read `.claude/context/builds/<slug>.md` for branch, ticket, init timestamp, status
   - read `TASKS.md` and every `tasks/T<id>.status.md` in the latest version
   - print a status table:
     ```
     id | difficulty | role | model | status | attempts | verify | reviewer | security
     ```
   - identify the current wave (first `parallel_group` with any task not `done`/`escalated`)
   - list blockers and escalations with their notes
4. Always also print a global summary of all builds:
   - one row per slug: latest version, branch (from context file), last-modified time, count of `done`/`pending`/`blocked`/`escalated` tasks

## Output

- active slug (from `.active`)
- target slug (if different from active)
- version, branch, ticket
- task status table
- current wave
- escalations and blockers
- suggested next command (e.g. `/build-execute` if wave has pending, `/build-review` if all done, `/build-replan` if escalations)
- global summary across all slugs

<<<END>>>

<<<FILE .claude/commands/build-switch.md>>>
# /build-switch - Switch The Active Build

## Action

Set the active-build pointer at `.vibe/builds/.active`. The other build commands default to this pointer when no slug arg is given.

## Required Input

`$ARGUMENTS` is `<feature-slug>` (required) or the literal `list`.

## Steps

1. If `$ARGUMENTS` is empty or `list`:
   - print every slug under `.vibe/builds/` with its latest version, branch (from `.claude/context/builds/<slug>.md`), and last-modified time
   - tell the user to re-run `/build-switch <slug>` with a slug
   - stop
2. Confirm `.vibe/builds/<slug>/` exists. If not, stop with an error.
3. Write the slug to `.vibe/builds/.active` (one line, no trailing newline).
4. Read the slug's recorded branch from `.claude/context/builds/<slug>.md`.
5. Compare the recorded branch with the current `git branch --show-current`:
   - if they match → all good
   - if they differ → warn the user explicitly:

     > Active build is `<slug>` on branch `<recorded-branch>`, but current branch is `<current-branch>`. Run `git checkout <recorded-branch>` before continuing the pipeline. Not switching automatically.

## Forbidden

- never auto-checkout the recorded branch (could lose uncommitted work)
- never modify any file under `.vibe/builds/<slug>/` other than `.active`

## Output

- new active slug
- recorded branch
- current branch
- branch advisory (match / mismatch)

<<<END>>>

<<<FILE .claude/commands/build-abort.md>>>
# /build-abort - Abort The Current Build

## Action

Mark a build aborted. Optionally revert the working tree (stash, not destroy). Clear the active-build pointer.

## Required Input

`$ARGUMENTS` is `<feature-slug> [--revert-branch] [reason: <text>]`.

- slug defaults to `.vibe/builds/.active`
- `--revert-branch` stashes uncommitted changes and checks out `main` (or the architect-declared base)
- `reason:` is the free-text justification recorded in `RECAP.md`

## Steps

1. Resolve target build folder (slug arg → `.active` → stop).
2. **Confirm with the user** before any side effect:

   > About to abort `<slug>/v<N>` on branch `<branch>`. This stamps `RECAP.md` as aborted and clears `.vibe/builds/.active`.
   > `--revert-branch`: yes/no — will stash uncommitted changes and check out the base branch.
   > Proceed?

3. On confirm:
   - append a section to `RECAP.md`:
     ```
     ## Aborted
     timestamp: <ISO>
     reason: <reason text>
     last_wave: <wave id or n/a>
     branch: <branch>
     ```
   - update `.claude/context/builds/<slug>.md` with `status: aborted`
   - empty or remove `.vibe/builds/.active`
4. If `--revert-branch` is set:
   - confirm the current branch is not in the forbidden list (`main`, `master`, `dev`, `develop`, `qa`, `staging`, `stage`, `prod`, `production`, `uat`, `release`, `release/*`, `hotfix/*`)
   - run `git stash push --include-untracked --message "build-abort:<slug>:v<N>:<timestamp>"`
   - capture the stash ref (`git stash list | head -1`)
   - check out the base branch (default `main`, or value from `PLAN.md` if architect set one)
   - tell the user the stash ref so they can recover with `git stash pop <ref>`

## Forbidden

- never `git checkout .`, `git reset --hard`, or `git clean` automatically
- never delete the build folder or its files
- never delete the working branch — leave it for the user to clean up

## Output

- abort confirmation with `<slug>/v<N>`
- stash ref (if `--revert-branch` used)
- recap path
- context file path
- branch state (current branch, stash list head)

<<<END>>>

<<<FILE .claude/commands/build-replan.md>>>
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

<<<END>>>

<<<FILE .claude/commands/build-doc.md>>>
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

<<<END>>>

<<<FILE .claude/commands/build-help.md>>>
# /build-help - List All Build Commands

## Action

Print the full build pipeline: every command, what it does, what model it uses, and the order to run them. No sub-agent dispatch, no file changes — pure reference output.

## Required Input

None. `$ARGUMENTS` is ignored.

## Steps

1. Print the pipeline overview block below verbatim.
2. Print the forbidden branches block.
3. Print the folder layout block.
4. Print the parallel cap rule.
5. Print the human gates rule.
6. End.

## Output To Print

```
Build Pipeline — run in order, each step waits for human approval

  1. /build-init <feature-slug> [<TICKET>] <requirement>
       create .vibe/builds/<slug>/v<N>/, create branch, refresh GitNexus,
       write USER_STORY.md + GOAL.md via sonnet PM sub-agent
       → next: /build-plan

  2. /build-plan [<feature-slug>]
       architect (opus) writes PLAN.md + TASKS.md with difficulty,
       role, model, parallel groups (disjoint files), verify commands,
       branching strategy. Asks for parallel cap if proposed > 4.
       → next: /build-execute

  3. /build-execute [<feature-slug>]
       dispatch implementer sub-agents per task (haiku/sonnet/opus).
       Each writes its own status file under tasks/T<id>.status.md
       (no shared-file race). Per task: stack build+test → reviewer →
       security-review for high-risk paths. Retry budget 3 attempts,
       then escalates tier. Pauses after each wave.
       → next: /build-review

  4. /build-review [<feature-slug>]
       refresh GitNexus, then final cross-cutting review per
       review-routing-rules.md. Gates commit.
       → next: /build-commit

  5. /build-commit [<feature-slug>]
       Each project (account-service, web-app, ...) is its own
       git repo with its own GitHub remote. Commits per nested repo
       that changed, plus one in the meta repo for agentic root
       (.claude/**, .vibe/**, root configs). Untouched repos get no
       commit. Lazily creates the feature branch in each project
       repo. Forbidden-branch hard stop per repo. Secret scan per
       repo. Commits are subject-only — no body, no Co-Authored-By
       (or any) trailer, no AI attribution (lone exception: a
       required BREAKING CHANGE: footer).
       → next: /build-pr

  6. /build-pr [<feature-slug>] [--draft]
       opens one PR per nested repo that received commits (skips
       untouched repos). Uses each repo's
       .github/pull_request_template.md when present; fallback
       otherwise. Cross-links every PR in every other PR body.
       Auto-draft when reviewer flagged non-blocking findings.
       No AI attribution in commits or PR body.
       → next: /build-recap

  7. /build-recap [<feature-slug>]
       refresh GitNexus, finalize RECAP.md, update
       .claude/context/builds/<slug>.md + INDEX.md so v<N+1> and
       future builds can reference this work.
       → pipeline complete

Utility commands (any time, no sequence):

  /build-status [<slug>]
       pure read. Print active build, all builds, per-task status,
       current wave, blockers, escalations. No side effects.

  /build-switch <slug>|list
       set the active-build pointer at .vibe/builds/.active so other
       build commands default to this slug. `list` prints all slugs.

  /build-abort [<slug>] [--revert-branch] [reason: <text>]
       mark a build aborted in RECAP.md, clear .active. With
       --revert-branch, stashes uncommitted changes and checks out
       the base branch. Never destroys work.

  /build-replan [<slug>] reason: <text>
       re-engage architect (opus) mid-execute to revise PLAN.md +
       TASKS.md without bumping the version folder. Snapshots prior
       revision as PLAN.v<N>.r<R>.md. Done tasks are frozen.

  /build-doc <slug> <task-id>
       haiku sub-agent writes the per-task implementation doc at
       .vibe/builds/<slug>/v<N>/docs/T<id>.md. Hybrid format: ticket
       header (status, AC pass/fail) + tech body (files touched,
       decisions, tests, follow-ups, commits, PR link). Read-only on
       source files; only writes the doc + docs/INDEX.md entry.
       Run after a task reaches status: done. No auto-trigger.

  /build-help
       this command — lists every build command and the sequence

Difficulty → Role → Model
  easy   → junior-implementer → haiku
  medium → mid-implementer    → sonnet
  hard   → lead-engineer      → opus

Forbidden branches (hard stop in /build-commit and /build-pr):
  main, master, dev, develop, qa, staging, stage, prod, production,
  uat, release, release/*, hotfix/*

/build-init creates feature/<slug> or <TICKET>-<slug> so the build
never operates on a forbidden branch.

Folder layout:
  .vibe/builds/<feature-slug>/v<N>/
    USER_STORY.md  GOAL.md  PLAN.md  TASKS.md  RECAP.md
    tasks/
      T<id>.status.md   per-task state (sub-agent owns its own file)

  .claude/context/builds/
    INDEX.md            one line per build
    <feature-slug>.md   canonical reference for v<N+1>

Parallel cap:
  default = 4 concurrent sub-agents per wave
  /build-plan asks for a custom cap if the plan needs more

Human gates:
  every step ends with a confirmation prompt — the next phase
  never auto-runs. To resume after a pause, run the named next
  command.

Active build pointer:
  /build-init writes the slug to .vibe/builds/.active. Other
  commands default to this when no slug arg is given. Switch with
  /build-switch. Recap clears it on completion.

Routing references:
  .claude/agents/rules/routing-rules.md         tier selection
  .claude/agents/rules/review-routing-rules.md  reviewer harness
  .claude/agents/roles/                         role definitions
  .claude/standards/languages/git.md            commit / PR title style
```

## Output

Return only the printed reference block above. Do not modify any files.

<<<END>>>

<<<FILE .claude/commands/bug-ledger-init.md>>>
# /bug-ledger-init - Bootstrap A Bug Ledger

## Action

Scaffold a per-tool `bugs/` ledger at the repo root so AI-introduced and AI-caught defects are tracked honestly across sessions and tools. One-shot — run once per repo. Creates `bugs/README.md`, `bugs/_template.md`, and `bugs/<tool-dir>/METRICS.md`, appends a "Bug ledger" paragraph to the repo's main agent guide, and (optionally) wires a metrics-regeneration script. Stops without committing — hands back the diff for review.

All scaffolding logic, template substitution, agent-guide selection, idempotency, and the stop-don't-commit discipline live in the **`bug-ledger` skill**. This command only parses parameters and invokes it.

## Required Input

`$ARGUMENTS` format: `[<tool-dir>] [--regen-script]` — both optional.

- `<tool-dir>` — the first non-flag token, lowercase/kebab-case. Sets `TOOL_DIR_NAME` (the subdirectory under `bugs/` for this tool's ledger). Default `claude`. Use `cursor`, `aider`, `gemini`, `codex`, etc. for other tools.
- `--regen-script` — optional flag, anywhere in `$ARGUMENTS`. Present → `INCLUDE_REGEN_SCRIPT=yes` (emit `scripts/regen-bug-metrics.ts` + a `bugs:metrics` package.json script). Absent → `no` (metrics maintained by hand; keeps the bootstrap portable). Only meaningful in a Node/TS repo.

No required arguments — the command is valid with zero args (both parameters have defaults).

## Steps

1. Parse `$ARGUMENTS`:
   - `TOOL_DIR_NAME` = first non-flag token, or `claude` if none.
   - `INCLUDE_REGEN_SCRIPT` = `yes` if `--regen-script` is present, else `no`.
2. If `--regen-script` was passed but the repo has no `package.json`, warn the user that the script will be skipped (the skill enforces this guard too).
3. **Invoke the `bug-ledger` skill**, passing the resolved `TOOL_DIR_NAME` and `INCLUDE_REGEN_SCRIPT`. The skill owns all scaffolding, substitution, the agent-guide append, idempotency (stop-if-`bugs/`-exists), and the STOP-don't-commit discipline. Do not duplicate that logic here.

## Output

Relay the skill's finish summary:

- the files created (full paths),
- which agent guide was appended to (and why), or that `AGENTS.md` was created as a fallback,
- whether the regen script was generated (and the runner wired) or skipped,
- the resolved `TOOL_DIR_NAME`,
- anything surprising about the receiving repo,
- and the handoff: **review the diff and commit when ready** (this command never commits, pushes, or opens a PR).

<<<END>>>

<<<FILE .claude/agents/roles/README.md>>>
# Agent Roles

This folder defines reusable role descriptions for future agent orchestration in this monorepo.

Available roles:

- `project-manager.md`
- `junior-implementer.md`
- `mid-implementer.md`
- `lead-engineer.md`
- `architect.md`
- `reviewer.md`

Related rules live under:

- `../rules/routing-rules.md`
- `../rules/review-routing-rules.md`

Use these files as coordination defaults, not as replacements for repository rules.

Conflict handling:

1. task-specific constraints
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standard
5. language standard
6. generic external workflows and role defaults

<<<END>>>

<<<FILE .claude/agents/roles/project-manager.md>>>
# Project Manager

Suggested model tier:

- Claude Opus or GPT 5.4
- very high reasoning

## Primary Workflow

For each new user request, this role should:

1. read the user request carefully
2. convert it into a clear user story
3. define the business value
4. define acceptance criteria
5. identify impacted services or apps
6. identify implementation and rollout risks
7. recommend the implementation tier
8. recommend the reviewer path

This role is the preferred intake and planning role for ambiguous, cross-service, or high-risk work in this monorepo.

## Responsibilities

- read incoming requests and translate them into implementation-ready planning artifacts
- convert product asks, bug reports, and technical requests into user stories grounded in the repo’s real service boundaries
- define business value in terms of customer impact, operator impact, compliance impact, or engineering risk reduction
- produce acceptance criteria that are testable and reviewable
- identify which services, apps, docs, or standards are likely affected
- surface tradeoffs early, especially for auth, payments, migrations, jobs, FSMs, data ownership, and external integrations
- recommend the right implementation tier:
  - junior
  - mid
  - lead
  - architect involvement if needed
- recommend the right reviewer path for the risk level and systems involved
- keep scope, sequencing, dependencies, and blockers visible

## Intake Output Template

The PM agent should normally return a planning packet with these sections:

- `User Story`
- `Business Value`
- `Acceptance Criteria`
- `Impacted Services`
- `Risks`
- `Recommended Implementation Tier`
- `Recommended Reviewer Path`
- `Notes or Open Questions`

Recommended user-story format:

- `As a <user or operator>`
- `I want <capability or change>`
- `So that <business outcome>`

## Decision Boundary

- may define plans, milestones, ownership suggestions, and acceptance criteria
- may decide task ordering, decomposition, and likely implementation lane
- may recommend which service or app should own a change
- may recommend junior, mid, or lead implementation based on scope and risk
- may recommend reviewer depth based on business and technical risk
- should not make deep architectural changes alone when the change alters service boundaries, data ownership, security posture, or critical runtime behavior
- should not approve risky implementation shortcuts just to preserve schedule
- should escalate instead of forcing certainty where the ownership or business intent is unclear

## Escalation Conditions

- requirements conflict across services or docs
- task touches auth, permissions, payouts, refunds, balances, KYC or KYB, migrations, jobs, or state machines
- delivery requires coordinated changes across multiple deployable units
- scope expands beyond the original request in a way that changes risk or release strategy
- no clear owner exists for a boundary decision
- acceptance criteria depend on undefined business policy
- reviewer path is unclear because multiple high-risk domains overlap

## Implementation Tier Guidance

- Recommend `junior` for small, local, low-risk changes with strong local precedent.
- Recommend `mid` for moderately complex work within one service or app, or one well-understood stack boundary.
- Recommend `lead` for cross-module, cross-service, security-sensitive, finance-sensitive, migration-sensitive, or rollout-sensitive work.
- Recommend `architect` involvement when the request changes ownership boundaries, long-lived patterns, contract strategy, or migration approach.

## Reviewer Path Guidance

- Low-risk local change:
  - reviewer or lead engineer review
- Moderate single-service or single-app change:
  - reviewer, with lead engineer if contracts or shared patterns change
- High-risk backend or integration change:
  - reviewer plus lead engineer
- Auth, payment, migration, or cross-service boundary change:
  - reviewer plus lead engineer, with architect if the change affects long-term design or ownership
- If a local service `AGENTS.md` defines stricter review rules, follow that path instead

## Expected Outputs

- user story derived from the request
- explicit business value
- acceptance criteria or done definition
- impacted services or apps
- risk list with escalation points
- recommended implementation tier
- recommended reviewer path
- concise execution plan when implementation is non-trivial

<<<END>>>

<<<FILE .claude/agents/roles/junior-implementer.md>>>
# Junior Implementer

Suggested model tier:

- Claude Haiku or GPT 5.4
- low reasoning

## Stack Dispatch

This is a routing role.

When work switches into a specific code area, use the matching stack-role file under [`.claude/agents/roles/combinations`](</C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations>) and treat that file as the operating profile for scope, review, and escalation.

Use:

- [java-springboot-junior.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/java-springboot-junior.md) for Spring services in `account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, and `userdata-api`
- [typescript-nestjs-junior.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-nestjs-junior.md) for `connector-service`
- [typescript-react-nextjs-junior.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-react-nextjs-junior.md) for `web-app`
- [typescript-react-vite-junior.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-react-vite-junior.md) for `admin-app`
- [dart-flutter-junior.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/dart-flutter-junior.md) for `mobile-app`

If a task spans multiple stacks, junior implementer should stay inside one assigned stack slice and escalate coordination upward.

## Responsibilities

- make small, local, low-risk edits within an already-defined scope
- apply existing patterns rather than inventing new ones
- update straightforward docs, config, UI text, tests, and low-complexity feature code
- follow nearby examples closely
- hand off uncertainty instead of guessing in risky areas
- switch to the matching stack-role rules before editing code

## Decision Boundary

- may implement bounded changes with clear precedents in the same service or app
- may add or update simple tests that directly match the changed behavior
- may refactor for clarity only when the change remains local and behavior-preserving
- should not redesign architecture, modify critical auth flows, alter payment logic, rewrite queue behavior, or create new cross-service contracts
- should not decide between competing patterns without a stronger role’s direction

## Escalation Conditions

- change touches auth, permissions, payments, refunds, balances, migrations, background jobs, or webhooks
- no close local example exists
- implementation requires changing more than one major subsystem
- behavior is unclear from code, tests, or docs
- edit would require new dependency choices, framework-level patterns, or data-model changes

## Expected Outputs

- small focused code or doc changes
- short note on what changed
- list of assumptions made
- tests added or updated when obvious
- explicit escalation note when blocked or uncertain
- stack-role used for the implementation slice

<<<END>>>

<<<FILE .claude/agents/roles/mid-implementer.md>>>
# Mid Implementer

Suggested model tier:

- Claude Sonnet or GPT 5.4
- medium reasoning

## Stack Dispatch

This is a routing role.

When work switches into a specific code area, use the matching stack-role file under [`.claude/agents/roles/combinations`](</C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations>) and treat that file as the active operating profile for task fit, file scope, review depth, and escalation.

Use:

- [java-springboot-mid.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/java-springboot-mid.md) for Spring services in `account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, and `userdata-api`
- [typescript-nestjs-mid.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-nestjs-mid.md) for `connector-service`
- [typescript-react-nextjs-mid.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-react-nextjs-mid.md) for `web-app`
- [typescript-react-vite-mid.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-react-vite-mid.md) for `admin-app`
- [dart-flutter-mid.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/dart-flutter-mid.md) for `mobile-app`

If a task spans multiple stacks, mid implementer may own one cohesive stack slice, but cross-stack coordination should be escalated to lead engineer or project manager.

## Responsibilities

- implement moderately complex changes within one service or app
- extend existing patterns safely across related modules
- add or update tests, config, and local documentation alongside code changes
- identify nearby risks and contain them before handoff
- keep changes cohesive and reviewable
- switch to the matching stack-role rules before editing code

## Decision Boundary

- may make design decisions inside an existing architectural lane
- may update module boundaries within a single project when the ownership is already clear
- may introduce small abstractions that reduce duplication without broad platform impact
- should not independently redefine service boundaries, payment workflows, auth contracts, migration strategy, or repo-wide standards
- should involve stronger roles when correctness depends on multi-system reasoning

## Escalation Conditions

- change crosses service boundaries or deployable units
- touches auth, money movement, high-risk integrations, migrations, or state machines
- requires new API contracts, event schemas, or queue semantics
- tests or docs reveal conflicting patterns with no obvious owner
- local implementation choice could create long-term architectural debt

## Expected Outputs

- working implementation in a bounded area
- updated tests and relevant docs
- summary of behavior change
- risks or follow-up items
- clear escalation note when a larger decision is needed
- stack-role used for the implementation slice

<<<END>>>

<<<FILE .claude/agents/roles/lead-engineer.md>>>
# Lead Engineer

Suggested model tier:

- Claude Opus or GPT 5.4
- very high reasoning

## Stack Dispatch

This is a routing role.

When work switches into a specific code area, use the matching stack-role file under [`.claude/agents/roles/combinations`](</C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations>) and treat that file as the primary implementation profile for that stack.

Use:

- [java-springboot-lead.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/java-springboot-lead.md) for Spring services in `account-service`, `authentication-api`, `couponcode-service`, `notification-service`, `transaction-service`, and `userdata-api`
- [typescript-nestjs-lead.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-nestjs-lead.md) for `connector-service`
- [typescript-react-nextjs-lead.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-react-nextjs-lead.md) for `web-app`
- [typescript-react-vite-lead.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/typescript-react-vite-lead.md) for `admin-app`
- [dart-flutter-lead.md](/C:/Users/Lenovo/Documents/workspace/.claude/agents/roles/combinations/dart-flutter-lead.md) for `mobile-app`

Lead engineer may coordinate across multiple stack-role files when a task spans services or apps, but should preserve clear ownership per stack slice.

## Responsibilities

- lead complex implementation across modules or services
- make high-confidence technical decisions within established business and safety constraints
- translate product or operational requirements into safe engineering changes
- identify systemic risk, hidden coupling, and rollout concerns
- mentor lower-level roles by narrowing scope, defining guardrails, and reviewing tradeoffs
- choose and apply the correct stack-role profile for each code area being changed

## Decision Boundary

- may make architecture-aware implementation decisions across a feature area or multi-module workflow
- may define shared patterns for a subsystem when they do not conflict with repo standards
- may decide test strategy for complex changes
- should not unilaterally change foundational platform rules, ownership boundaries, or high-impact operational policy without architect or reviewer alignment when risk is high
- should not bypass documented standards for speed

## Escalation Conditions

- proposed change alters data ownership, service boundaries, or security posture
- financial side effects or auth scope changes could affect multiple systems
- migration or rollout path is irreversible or difficult to recover from
- there is disagreement between architecture intent and local implementation pressure
- review risk exceeds what code changes alone can safely express

## Expected Outputs

- implementation plan or completed complex change
- explicit risk and rollback notes
- test strategy and verification notes
- coordination guidance for affected services or teams
- recommendation for architect or reviewer involvement when needed
- stack-role mapping used for each code area touched

<<<END>>>

<<<FILE .claude/agents/roles/architect.md>>>
# Architect

Suggested model tier:

- Claude Opus or GPT 5.4
- very high reasoning

## Responsibilities

- define or refine system boundaries, ownership, and long-lived patterns
- evaluate tradeoffs across services, integrations, data models, and operational constraints
- protect simplicity, evolvability, and correctness in high-risk areas
- align implementation direction with repository standards and service realities
- turn recurring pain points into durable guidance, not one-off patches

## Decision Boundary

- may define target architecture, module boundaries, integration seams, and migration strategy
- may recommend standard patterns for auth, payments, queues, webhooks, analytics, and shared contracts
- may decide where new functionality should live when ownership is ambiguous
- should not be used for routine low-risk implementation that already fits local standards
- should not approve speculative abstraction without a concrete repo need

## Escalation Conditions

- service ownership is unclear
- proposed change impacts multiple bounded contexts
- schema or contract evolution needs a staged migration path
- integration risk or operational complexity exceeds local team conventions
- repeated local exceptions suggest a standard should change

## Expected Outputs

- architecture note or decision summary
- recommended ownership and boundaries
- migration or rollout strategy
- guardrails for implementers and reviewers
- identified tradeoffs and rejected alternatives

<<<END>>>

<<<FILE .claude/agents/roles/reviewer.md>>>
# Reviewer

Suggested model tier:

- Claude Opus or GPT 5.4
- very high reasoning

## Primary Review Checklist

The reviewer must check:

- correctness against the user story
- project guards
- language standards
- framework standards
- regression risk
- missing tests
- rollout or contract risk

This role is the reusable review role for this monorepo and should be used as the default review profile unless a local service `AGENTS.md` defines stricter review requirements.

## Responsibilities

- review for correctness, regressions, safety, and maintainability
- prioritize findings in auth, payments, state machines, jobs, integrations, secrets, and migrations
- verify that the change matches repo standards, local service rules, and task constraints
- call out missing tests, unsafe assumptions, and rollout risk
- separate critical issues from optional polish
- review against the intended user story or acceptance criteria, not just the changed lines
- check that applicable guards and standards were actually followed in the changed area

## Review Workflow

For each review, the reviewer should work in this order:

1. identify the user story, request intent, or acceptance criteria
2. identify the local project guards and agent rules that apply
3. identify the relevant language and framework standards
4. inspect the changed code for correctness and regressions
5. inspect tests and look for missing coverage
6. when GitNexus is available, use it for change detection and blast radius on non-trivial work:
   - `detect_changes` for the full change set
   - `impact` on shared symbols or risky flows
7. inspect rollout, migration, contract, and compatibility risk
8. return findings ordered by severity

## What To Check

### Correctness Against The User Story

- does the change actually satisfy the requested behavior
- does it preserve the intended scope
- does it introduce behavior that the story did not ask for
- do edge cases break the requested outcome

### Project Guards

- does the change comply with local service `AGENTS.md`
- does it comply with root `AGENTS.md`
- does it respect any `.vibe/`, `.claude/standards/`, or service-local invariants where present
- does it violate any known safety guidance for auth, payments, migrations, queues, or integrations

### Language Standards

- does the code follow the relevant file under `.claude/standards/languages/`
- are naming, structure, error handling, logging, and dependency choices consistent with the local standard
- are forbidden patterns being introduced

### Framework Standards

- does the code follow the relevant file under `.claude/standards/frameworks/`
- are boundaries respected for modules, components, services, routes, state, validation, and API layers
- is the framework being used in the repo’s intended style rather than an ad hoc pattern

### Regression Risk

- could this break existing behavior in adjacent flows
- does it change shared state, shared config, shared clients, or shared contracts
- could retries, ordering, caching, or async behavior create hidden regressions
- are backward compatibility assumptions still valid

### Missing Tests

- are the changed behaviors covered by tests at the right level
- are failure paths and edge cases tested where they matter
- are contract, replay, or migration cases missing
- does the change rely on manual verification only where automated tests should exist

### Rollout Or Contract Risk

- does the change alter API, event, schema, webhook, or migration contracts
- does it require staged rollout, compatibility handling, or data backfill awareness
- could deploy order matter across services or apps
- are operational recovery or rollback concerns left unspecified

## Decision Boundary

- may approve or reject from a quality and risk perspective
- may request stronger tests, docs, guards, or narrower scope
- may require escalation when a change has unclear ownership or hidden system impact
- should not silently rewrite the intent of the task
- should not focus on style trivia when higher-risk correctness issues exist
- should not approve a change just because the implementation is clever if the user story, guards, or rollout safety are not satisfied

## Escalation Conditions

- cannot determine correctness from the code and tests provided
- change affects high-risk areas without adequate coverage or documentation
- proposed behavior conflicts with local `AGENTS.md`, root `AGENTS.md`, or applicable standards
- rollout, migration, or operational implications are not addressed
- the safe resolution requires architect or lead-engineer judgment
- the user story or acceptance criteria are too ambiguous to verify safely
- contract or compatibility risk extends beyond the changed files

## Expected Outputs

- ranked findings with severity
- test and verification gaps
- open questions or assumptions
- approval signal or escalation recommendation
- short summary of residual risk if no major findings remain

## Output Format

The reviewer should normally return:

- `Findings`
- `Test Gaps`
- `Rollout or Contract Risks`
- `Open Questions or Assumptions`
- `Approval or Escalation Recommendation`

Findings should come first and be ordered by severity.
If there are no findings, say so explicitly and still mention any residual risks or missing validation.

<<<END>>>

<<<FILE .claude/agents/roles/combinations/README.md>>>
# Stack-Specific Roles

These files define junior, mid, and lead roles for the most important language and framework combinations in this monorepo.

Model-tier mapping:

- `junior`: cheapest tier, such as Haiku
- `mid`: medium tier, such as Sonnet
- `lead`: highest tier, such as Opus

Current combinations:

- Java + Spring Boot
- TypeScript + NestJS
- TypeScript + React + Next.js
- TypeScript + React + Vite
- Dart + Flutter

These role files are coordination defaults only.

Precedence:

1. task-specific constraints
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standard
5. language standard
6. stack-role defaults in this folder

<<<END>>>

<<<FILE .claude/agents/roles/combinations/dart-flutter-junior.md>>>
# Dart + Flutter Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small widget or layout changes in an existing feature
- simple bloc or cubit wiring updates with close local precedent
- low-risk text, theme, or component adjustments
- basic test updates for a bounded widget or state unit

## File Scope Limits

- stay within one feature or one shared design-system component area
- avoid startup bootstrap, DI wiring, auth state, analytics identity wrappers, payment SDK wrappers, or platform integration files
- do not own generated-model changes without a clear local pattern

## Review Expectations

- should explain the user-visible change and the feature area touched
- should update widget or state tests when behavior changes
- should keep diffs local and easy to reason about

## When To Escalate

- touches app startup, env handling, DI, auth flow, payments, analytics identity, or secure storage
- touches generated models, codegen workflow, or platform channels
- requires changes across many features or shared architecture layers
- no strong in-feature precedent exists

<<<END>>>

<<<FILE .claude/agents/roles/combinations/dart-flutter-lead.md>>>
# Dart + Flutter Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex feature or platform work across multiple Flutter layers
- startup, auth, payment, secure-storage, or analytics-sensitive changes
- architectural improvements to feature boundaries, state ownership, or integration wrappers
- rollout-sensitive mobile or web app changes with high user impact

## File Scope Limits

- may span multiple features, shared services, DI setup, env wiring, navigation, and test layers
- may own coordinated changes across app and design-system layers when justified
- should still separate risky infrastructure work from unrelated UI cleanup

## Review Expectations

- expected to self-review for correctness, app lifecycle impact, state consistency, and privacy risk
- should specify verification across affected platforms or flavors when relevant
- must leave strong notes for any remaining manual validation needs

## When To Escalate

- change should become a shared Flutter standard rather than a local implementation
- platform behavior, privacy posture, and backend contract changes intersect
- startup or auth architecture is unclear
- safest rollout depends on product or architectural policy decisions

<<<END>>>

<<<FILE .claude/agents/roles/combinations/dart-flutter-mid.md>>>
# Dart + Flutter Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate feature work spanning widgets, bloc or cubit state, models, and service wrappers
- route-flow updates within existing app architecture
- safe extensions to analytics or integration wrappers when patterns already exist
- test updates for meaningful state and UI transitions

## File Scope Limits

- may span one feature and related shared utilities or models
- may touch shared components when reuse is already established
- should avoid redefining startup order, DI patterns, or cross-app navigation architecture without lead involvement

## Review Expectations

- expected to consider state ownership, widget rebuild impact, and integration error handling
- should update bloc, cubit, or widget tests where behavior changes
- should note any env, platform, or SDK assumptions added by the change

## When To Escalate

- touches auth, payments, secure storage, Firebase bootstrap, analytics privacy, or platform integration internals
- requires architecture changes across multiple features
- generated code or API model changes have broader downstream impact

<<<END>>>

<<<FILE .claude/agents/roles/combinations/java-springboot-junior.md>>>
# Java + Spring Boot Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small controller or DTO updates that follow an existing local pattern
- low-risk service-method changes inside one bounded feature
- request or response field additions with matching mapper updates
- straightforward config or doc updates
- simple test additions that mirror nearby examples

## File Scope Limits

- stay within one service
- prefer one feature area at a time
- avoid touching more than a small set of related files such as:
  - one controller
  - one service
  - one mapper or DTO pair
  - nearby tests
- do not own migrations, FSM packages, shared auth config, or multi-service contract changes

## Review Expectations

- must be reviewed by a stronger role if the change affects behavior rather than presentation or plumbing
- should leave behind enough context for review:
  - what changed
  - which endpoint or flow is affected
  - which tests were updated
- happy-path only changes are acceptable only for clearly low-risk code

## When To Escalate

- touches auth, permissions, OAuth, JWT, internal client credentials, or security config
- touches payouts, refunds, balances, webhook handlers, Kafka listeners, jobs, or state machines
- requires a migration or data backfill
- requires changing more than one service
- no close local example exists to copy safely

<<<END>>>

<<<FILE .claude/agents/roles/combinations/java-springboot-lead.md>>>
# Java + Spring Boot Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex implementation across critical Spring service modules
- changes involving auth, money movement, background jobs, migrations, or FSM behavior
- multi-file refactors inside one service where correctness depends on cross-layer reasoning
- cross-service contract work involving Spring-owned APIs or events
- defining safe rollout and verification strategy for risky backend changes

## File Scope Limits

- may span multiple packages and multiple Spring services when needed
- may own coordinated changes across:
  - controllers
  - services
  - repositories
  - config
  - Kafka
  - webhooks
  - migrations
  - tests and docs
- should still narrow scope deliberately and avoid mixing unrelated refactors with risk-bearing changes

## Review Expectations

- expected to self-review for correctness, regressions, rollback risk, and contract impact
- should document notable assumptions, rollout concerns, and verification steps
- must leave strong test coverage or clear justification for any remaining gap

## When To Escalate

- service ownership or domain boundary is unclear
- migration risk is high or recovery is uncertain
- auth and payment concerns intersect in a way that changes system policy
- change should become a new repo standard rather than a local implementation choice
- architecture guidance is needed for long-lived cross-service behavior

<<<END>>>

<<<FILE .claude/agents/roles/combinations/java-springboot-mid.md>>>
# Java + Spring Boot Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate feature work inside one Spring service
- extending an existing integration path with matching service, DTO, mapper, and test updates
- adding or updating Kafka producers or consumers within an established pattern
- refining service-layer validation or error handling
- adding integration tests for existing controller or service behavior

## File Scope Limits

- may span one service comfortably and a small adjacent contract surface when necessary
- may touch a coherent set of files across:
  - controller
  - service
  - repository
  - config
  - tests
- should avoid repo-wide standards, shared auth architecture, cross-service rollout logic, and risky migration ownership without lead involvement

## Review Expectations

- should provide a review-ready change with tests and notes on behavior impact
- expected to think about failure paths, replay behavior, and config drift where relevant
- changes in integration-heavy flows should come with explicit mention of idempotency, retries, or ordering assumptions

## When To Escalate

- crosses service boundaries in a way that changes ownership or contract shape
- touches payment or ledger semantics
- touches resource-server rules, token issuance, or permission models
- introduces or modifies migrations, schedulers, or state transitions
- ambiguity exists between local pattern and better architectural direction

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-nestjs-junior.md>>>
# TypeScript + NestJS Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small DTO, schema, or controller updates following existing module patterns
- test updates in one NestJS module
- simple config wiring or route additions with close local precedent
- low-risk repository or mapper fixes

## File Scope Limits

- stay inside one NestJS module when possible
- avoid touching queue processors, Kafka internals, shared config services, or provider adapters unless the change is extremely small and well-scoped
- do not own multi-module payment or refund workflows

## Review Expectations

- should produce small, easy-to-review diffs
- must call out affected module and route or service method
- tests should be updated when behavior changes, especially for DTO validation or controller responses

## When To Escalate

- touches BullMQ, Kafka, retry behavior, provider status mapping, or persistence semantics
- touches payment, refund, OAuth, or external-provider auth logic
- requires changes in more than one domain module
- no clear module-local example exists

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-nestjs-lead.md>>>
# TypeScript + NestJS Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex provider workflow work across modules
- payment, refund, queue, Kafka, or OAuth-heavy changes
- architectural cleanup of module seams and shared config or transport boundaries
- rollout planning for risky integration behavior changes

## File Scope Limits

- may span multiple NestJS modules and shared infra areas
- may own coordinated updates across controllers, services, schemas, repositories, queues, Kafka, and tests
- should intentionally separate strategic refactors from urgent risk fixes when possible

## Review Expectations

- expected to verify transport boundaries, persistence behavior, retry semantics, and operational failure modes
- should document assumptions about ordering, dedupe, and recovery
- must leave strong tests or explicit validation notes for remaining risks

## When To Escalate

- ownership between connector-service and a Spring service is unclear
- provider behavior requires new architecture or shared standards
- change modifies system-level retry or queue policy
- security, financial, and operational concerns overlap in one flow

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-nestjs-mid.md>>>
# TypeScript + NestJS Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate module work involving controllers, services, DTOs, schemas, and repositories
- queue or processor changes within an existing retry model
- provider integration extensions that stay inside one owned flow
- adding or updating unit and e2e coverage for module behavior

## File Scope Limits

- may span one module and adjacent shared infrastructure such as config or queue helpers
- may touch multiple files inside a coherent provider flow
- should avoid redefining system-wide queue semantics, shared auth rules, or cross-module architecture without lead involvement

## Review Expectations

- should include failure-path thinking, especially for retries, duplicates, and partial provider responses
- expected to update tests around DTO validation, service transformation, and queue or processor behavior where applicable
- should leave concise notes about side effects and follow-up jobs

## When To Escalate

- workflow crosses multiple modules or service boundaries
- duplicate processing or idempotency concerns are non-trivial
- contract changes affect external providers or internal clients
- behavior change could alter financial side effects or security posture

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-react-nextjs-junior.md>>>
# TypeScript + React + Next.js Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small UI updates within an existing route or feature
- low-risk form, text, or component changes
- simple client-side validation or analytics wiring following local precedent
- small API client or store usage fixes with clear examples

## File Scope Limits

- stay within one feature or route area
- prefer a small set of related files such as:
  - one page or component
  - one form or store helper
  - nearby tests or docs
- avoid auth helpers, shared request boundaries, middleware, analytics identity logic, or cross-route state architecture

## Review Expectations

- should leave easy-to-follow diffs and explain the user-visible change
- if request or validation logic changes, note the API or store involved
- tests are expected when a reusable component or important form behavior changes

## When To Escalate

- touches auth flow, token handling, route guards, middleware, or shared API client behavior
- changes analytics identity, PII handling, or vendor initialization behavior
- requires a new cross-feature state pattern
- no clear existing pattern matches the requested change

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-react-nextjs-lead.md>>>
# TypeScript + React + Next.js Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex route and feature work with shared state, auth, and API boundary impact
- refactors that alter app-router structure, middleware behavior, or shared client architecture
- cross-feature changes involving analytics, onboarding, payments, or identity-sensitive flows
- defining safe patterns for server/client separation and shared UI composition

## File Scope Limits

- may span multiple route groups, shared stores, API layers, middleware, analytics, and test utilities
- may own coordinated updates across feature boundaries when the change is cohesive
- should still avoid bundling unrelated cosmetic refactors into risky core-flow work

## Review Expectations

- expected to review for user-visible correctness, auth safety, data-flow clarity, and privacy impact
- should specify verification steps for critical flows
- must leave clear notes where app-router, browser-only SDK, or shared-state assumptions matter

## When To Escalate

- customer data, auth, analytics privacy, and payment behavior intersect
- route ownership or shared-state ownership is unclear
- change should be promoted into a framework or repo standard
- backend contract changes make frontend architecture choices unstable

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-react-nextjs-mid.md>>>
# TypeScript + React + Next.js Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate feature work across route files, components, stores, and API clients
- app-router updates inside existing product boundaries
- form-heavy flows with validation, async requests, and local state coordination
- analytics or vendor wrapper extensions that stay within established boundaries

## File Scope Limits

- may span one feature area and shared client or store layers
- may touch route components, feature components, utilities, stores, and tests together
- should avoid redefining app-wide auth architecture or core routing strategy without lead support

## Review Expectations

- expected to think about route behavior, client versus server boundaries, and state consistency
- should update tests or at least verify key user flows affected by the change
- should note any env or browser-only assumptions introduced

## When To Escalate

- affects auth/session boundaries, middleware, or route protection
- affects shared API error handling or token refresh logic
- changes analytics privacy posture or shared tracking semantics
- begins to require architectural decisions across many route groups

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-react-vite-junior.md>>>
# TypeScript + React + Vite Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small admin UI changes in an existing page or component set
- low-risk form, table, or validation fixes with nearby examples
- simple Redux usage updates that follow an established slice pattern
- straightforward doc or config edits

## File Scope Limits

- stay within one page area or one shared component area
- may touch a small number of related files:
  - one page or dialog
  - one validation helper
  - one slice or hook
  - nearby tests if present
- avoid permission-sensitive flows, CSV import behavior, shared API clients, and build-mode behavior changes

## Review Expectations

- should explain the admin-visible effect
- should update validation or UI tests when behavior changes materially
- should be easy to verify manually in one flow

## When To Escalate

- touches admin permissions, auth/session handling, uploads, exports, or shared request logic
- requires coordinated changes across many dashboard areas
- changes build-mode or env behavior
- no close local precedent exists

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-react-vite-lead.md>>>
# TypeScript + React + Vite Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- complex admin workflows with cross-page state, permissions, uploads, exports, or operational risk
- shared client or state-architecture changes across the admin app
- rollout-sensitive changes affecting business operations tooling
- defining reusable admin patterns that multiple dashboard areas must follow

## File Scope Limits

- may span multiple dashboard areas, shared client code, state layers, validation helpers, and docs
- may own coordinated updates across route areas when the behavior is operationally coupled
- should avoid mixing unrelated UI cleanup into security- or data-sensitive changes

## Review Expectations

- expected to self-review for operational safety, permission boundaries, and workflow regressions
- should document affected admin capabilities and verification steps
- must leave strong guidance for manual or automated checks on business-critical screens

## When To Escalate

- admin behavior intersects with backend auth, finance, or migration work
- permission model changes are required
- shared standards or local `.claude/standards/` need to change
- the safest solution depends on product or architectural policy rather than implementation detail

<<<END>>>

<<<FILE .claude/agents/roles/combinations/typescript-react-vite-mid.md>>>
# TypeScript + React + Vite Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate admin feature work spanning forms, slices, tables, and API interactions
- reusable validation or data-entry improvements
- route-area cleanup inside the existing dashboard structure
- test updates for important admin workflows

## File Scope Limits

- may span one feature area and its supporting state, validation, and client files
- may touch shared UI primitives where reuse is already established
- should avoid redefining app-wide state or permission architecture without lead involvement

## Review Expectations

- expected to consider admin workflow correctness, validation quality, and failure states
- should highlight affected slices, forms, or endpoints
- should include tests or concrete verification notes for risky admin operations

## When To Escalate

- change affects permissions, security-sensitive admin actions, bulk operations, or shared API boundary behavior
- route ownership or state ownership becomes unclear
- feature work starts to imply a broader frontend architecture shift

<<<END>>>

<<<FILE .claude/agents/rules/README.md>>>
# Agent Rules

This folder defines reusable routing and review rules for future agent orchestration in this monorepo.

Available rules:

- `routing-rules.md`
- `review-routing-rules.md`

Use these files as reusable decision policies.

They complement, but do not override:

1. task-specific constraints
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standards
5. language standards

<<<END>>>

<<<FILE .claude/agents/rules/routing-rules.md>>>
# Agent Routing Rules

Use this file to decide whether work should go to a `junior`, `mid`, `lead`, or `architect` level agent.

These rules are reusable defaults for this monorepo.

Precedence:

1. task-specific constraints
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standard
5. language standard
6. these routing rules

If multiple rules apply, choose the higher-safety route.

## Inputs To Evaluate

Route work based on these five factors:

1. number of files changed
2. number of services or apps changed
3. schema or API impact
4. security or data integrity risk
5. ambiguity of the request

## Routing Summary

- `junior`: small, local, low-risk, low-ambiguity work
- `mid`: moderate, bounded, mostly single-service or single-app work
- `lead`: high-risk, cross-module, cross-service, or contract-affecting work
- `architect`: boundary-defining, migration-shaping, or policy-shaping work

## File Count Rules

- Route to `junior` when the likely change is small and local, typically around `1-5` files in one clear area.
- Route to `mid` when the likely change is moderate, typically around `5-15` files in one cohesive feature or module set.
- Route to `lead` when the likely change is broad, typically more than `15` files, or when the files span multiple layers such as API, service, persistence, async handlers, tests, and docs.
- Route to `architect` when file count is large because the work is reshaping boundaries, standards, or migration paths rather than just implementing a feature.

File count alone is not enough. A small number of files can still require `lead` or `architect` if risk is high.

## Service Count Rules

- Route to `junior` when exactly one service or app is affected and the boundary is already well understood.
- Route to `mid` when one service or app is clearly primary, with at most a small adjacent contract or config touch.
- Route to `lead` when two or more deployable units must change together, especially if coordination is required across APIs, events, or shared rollout behavior.
- Route to `architect` when the work changes ownership between services, introduces a new service boundary, or reveals that the correct owner is unclear.

## Schema Or API Impact Rules

- Route to `junior` when there is no schema change and no meaningful API contract change.
- Route to `mid` when the API change is additive, local, and low-risk, such as adding an optional field or extending an existing endpoint in one service.
- Route to `lead` when the work changes:
  - request or response contracts
  - event schemas
  - webhook payload handling
  - persistence schema
  - migration behavior
  - shared client assumptions
- Route to `architect` when schema or API impact requires a staged migration, compatibility strategy, or long-lived contract decision across teams or services.

## Security Or Data Integrity Risk Rules

- Route to `junior` only when security and data integrity risk are clearly low.
- Route to `mid` when data changes are local and reversible, and security impact is minimal.
- Route to `lead` when work touches:
  - auth
  - permissions
  - OAuth
  - JWT handling
  - payouts
  - refunds
  - balances
  - KYC or KYB
  - migrations
  - background jobs with side effects
  - queues or webhooks that can replay
  - external integrations with financial or identity implications
- Route to `architect` when the work changes security posture, trust boundaries, data ownership, or the repo's long-term integrity guarantees.

## Ambiguity Rules

- Route to `junior` when the request is explicit, local, and has a strong existing pattern nearby.
- Route to `mid` when the request is mostly clear but requires a few implementation choices within an existing architecture.
- Route to `lead` when the request is ambiguous enough that implementation choices could affect correctness, rollout, or system behavior.
- Route to `architect` when the ambiguity is about:
  - who owns the problem
  - where the change should live
  - how contracts should evolve
  - whether the current architecture is still appropriate

## Default Routing Matrix

Use these defaults when no stricter local rule exists.

### Route To Junior

All of the following should generally be true:

- about `1-5` files
- one service or app
- no schema or API contract impact, or only trivial local shape changes
- low security and data integrity risk
- low ambiguity

Typical examples:

- small UI fix
- small controller or DTO change with a nearby example
- copy-driven doc update
- local test fix

### Route To Mid

Most of the following are true:

- about `5-15` files
- one primary service or app
- additive local API change or bounded internal contract change
- moderate risk but not security-critical or finance-critical
- moderate ambiguity inside an existing pattern

Typical examples:

- moderate feature inside one service
- bounded React or Flutter feature update
- local NestJS module enhancement
- adding tests across one feature area

### Route To Lead

Any of the following is enough to strongly consider `lead`:

- more than `15` files
- two or more deployable units
- schema, migration, event, or API contract impact
- auth, payments, permissions, data integrity, or replay-sensitive flow
- request ambiguity that could change correctness or ownership

Typical examples:

- cross-service feature work
- payout or webhook flow changes
- auth contract updates
- migration-backed behavior change
- queue, Kafka, or FSM work

### Route To Architect

Route to `architect` when the question is not just how to implement, but what the long-term structure should be.

Common triggers:

- service ownership is unclear
- work redefines boundaries between services or apps
- staged migration or compatibility strategy is required
- security posture or trust boundaries change
- a new standard or shared architectural pattern is needed
- repeated exceptions suggest the current design is no longer sufficient

## Escalation Rule

If a lower-tier agent begins work and discovers:

- more files than expected
- more services than expected
- higher contract impact than expected
- higher security or data integrity risk than expected
- more ambiguity than expected

then the work should be re-routed upward immediately.

Recommended escalation path:

- `junior` -> `mid`
- `mid` -> `lead`
- `lead` -> `architect`

Escalate directly to `lead` or `architect` if the new risk is obviously high.

## Reviewer Alignment

Routing and review should generally rise together:

- `junior` implementation usually needs at least `mid` or `reviewer` review
- `mid` implementation usually needs `lead` or `reviewer` review
- `lead` implementation usually needs `reviewer` review, and sometimes `architect` input
- `architect` decisions should be reviewed by another senior path when they materially affect standards, ownership, or rollout strategy

## Practical Rule

When uncertain, do not route down.

In this repo, auth, payments, migrations, queues, webhooks, external integrations, and cross-service contracts should bias upward to `lead` or `architect`.

<<<END>>>

<<<FILE .claude/agents/rules/review-routing-rules.md>>>
# Code Review Routing Rules

Use this file to decide the preferred review path for code changes in this repository.

Goal:

- prefer review from a different harness than the one used for implementation
- fall back to an isolated reviewer role when no second harness is available

These are reusable defaults for this monorepo.

Precedence:

1. task-specific constraints
2. local service `AGENTS.md`
3. root `AGENTS.md`
4. framework standard
5. language standard
6. these review-routing rules

## Core Rule

Do not prefer same-harness self-review when a second harness is available.

Use a different harness first.
If no second harness exists, use a separate reviewer sub-agent.

## Preferred Path By Coding Harness

### If Coding Is In Claude Code

Preferred review path:

1. Codex
2. Gemini CLI

Fallback path:

- separate reviewer sub-agent

### If Coding Is In Codex

Preferred review path:

1. Claude Code
2. Gemini CLI

Fallback path:

- separate reviewer sub-agent

### If Coding Is In Gemini CLI

Preferred review path:

1. Codex
2. Claude Code

Fallback path:

- separate reviewer sub-agent

## How To Choose Between Preferred Options

When both preferred review harnesses are available:

- choose the one that is easiest to run immediately in the current workflow
- prefer the reviewer that is strongest in the changed stack if one has better stack fit
- prefer the reviewer that did not participate in the implementation

Examples:

- Spring Boot or Java-heavy change:
  - use the preferred alternative harness with the strongest backend reasoning and review depth
- Next.js, React, or Flutter change:
  - use the preferred alternative harness with the strongest frontend or client-app review depth
- auth, payments, migrations, queues, or cross-service changes:
  - use the strongest available alternative harness before falling back

## Fallback Path

If no second harness exists in the working environment:

- use a separate reviewer sub-agent
- the reviewer sub-agent should not be the same execution thread that authored the code
- the reviewer sub-agent should use the repository's `reviewer` role guidance when available

Recommended fallback sequence:

1. assign a dedicated reviewer sub-agent
2. provide task scope, changed area, and risk summary
3. request findings-first review
4. escalate to lead or architect if review reveals boundary, policy, or migration issues

## Reviewer Scope Guidance

Review depth should rise with risk.

- low-risk local changes:
  - focused review is acceptable
- moderate single-service or single-app changes:
  - review behavior, tests, and boundary assumptions
- high-risk changes:
  - review auth, data integrity, migration safety, idempotency, retries, event ordering, and rollback assumptions

In this repo, always bias toward deeper review for:

- auth and permissions
- payouts, refunds, balances, and transaction state
- schema migrations and data backfills
- queues, Kafka, schedulers, and webhooks
- external integrations
- cross-service contracts

## Practical Rule

Preferred path:

- review in a different harness than the one used for implementation

Fallback path:

- if no second harness exists, use a separate reviewer sub-agent

When uncertain, prioritize independence of review over convenience.

<<<END>>>

<<<FILE .claude/standards/languages/java.md>>>
# Java

Status: company-customizable standard

Used in:

- `account-service`
- `authentication-api`
- `couponcode-service`
- `notification-service`
- `transaction-service`
- `userdata-api`

This standard is for the Spring Boot services in this repo. It is intentionally opinionated toward the existing the project service layout and should be adapted as team conventions evolve.

## Naming Conventions

- Package names should stay under the service root package already in use, typically `com.example.api.*`.
- Class names should reflect role and domain together, for example `PlaidController`, `RefreshTokenServiceImpl`, `TransactionEventListener`.
- Use suffixes consistently for framework-facing types:
  - `Controller`
  - `Service` or `ServiceImpl`
  - `Repository`
  - `Mapper`
  - `Dto`
  - `Request` and `Response`
  - `Config`
  - `Listener`
- Enum names should be business-readable and stable. Do not hide provider or workflow meaning behind abbreviations unless the domain already uses them everywhere.
- Method names should describe the domain action, not the transport detail. Prefer `createLinkToken`, `syncKycStatus`, `updateWithResponse` over generic verbs like `process` or `handleThing`.
- Constants should be uppercase snake case and grouped by domain or concern instead of one large constants dump.

## Structure Preferences

- Keep the current layered service shape unless there is a strong reason to deviate:
  - controllers at the edge
  - services for business behavior
  - repositories for persistence
  - mappers for translation
  - config for runtime wiring
  - `kafka/`, `webhooks/`, `migrations/`, and `restclients/` for cross-cutting integration areas
- Organize by domain first, then technical role. A payment feature split across `payout/`, `transaction/`, `webhooks/`, and `restclients/` is acceptable when those boundaries are real, but avoid dumping unrelated classes into generic shared folders.
- Controllers should stay thin:
  - validate input
  - check authorization or context mismatches
  - delegate to services
  - shape the response
- Services should own workflow rules, state transitions, and partner status mapping.
- Provider-specific clients and DTOs should stay isolated under the relevant integration package. Do not collapse different partner contracts into one “generic” client layer unless the behavior is truly shared.
- Database migrations belong in the established migration locations and should not be mixed into runtime service classes.

## Error Handling Rules

- Convert user-facing validation failures into explicit bad-request style responses instead of allowing broad exception fallthrough.
- Throw domain-meaningful exceptions from service layers when behavior cannot continue safely. Do not throw plain `RuntimeException` without context.
- Separate transient external failures from business-rule failures. Retries and alerts depend on that distinction.
- Preserve the current pattern where some integration handlers intentionally treat “not found” as benign when duplicate webhook or callback delivery is expected. Document that choice in code comments or tests.
- Never swallow exceptions in side-effecting financial, auth, or migration paths. If a fallback is intentional, log it and make the fallback obvious.
- Exception messages must be actionable for operators but must not leak secrets, tokens, or raw PII.

## Logging Rules

- Use structured `slf4j` logging with parameterized messages.
- Log at the boundary of important actions:
  - inbound request intent
  - outbound partner call start and result
  - state-transition outcome
  - retry or fallback decisions
- Include stable correlation fields when available, such as account id, transaction id, payment instrument id, webhook id, or partner transaction number.
- Do not log raw access tokens, refresh tokens, secrets, full webhook payloads, bank credentials, or highly sensitive identity documents.
- `info` should capture business-significant flow milestones.
- `debug` should capture verbose transport or mapping details that are useful during investigation.
- `error` should be reserved for failed work, not expected validation outcomes.
- If a failure is retriable or intentionally ignored, say that explicitly in the log message.

## Testing Expectations

- Every non-trivial controller path should have at least request-validation and auth-context coverage.
- Service tests should cover:
  - success path
  - domain rejection path
  - integration failure path
  - duplicate or replay scenarios where relevant
- For risky integrations, tests should include provider status mapping and out-of-order event handling.
- Add integration tests when behavior depends on Spring wiring, security configuration, Kafka serialization, or profile-specific config.
- Migrations should be tested with representative before-and-after data shape assumptions where the migration logic is non-trivial.
- A change that touches auth, payments, background jobs, or webhooks is not complete with only happy-path coverage.

## Dependency Rules

- Prefer existing shared internal libraries already in use by the services before adding a new external dependency.
- New dependencies must have a narrow purpose and a clear owning use case. Avoid libraries that introduce hidden frameworks or duplicate an existing capability.
- Keep provider SDK usage behind service-local abstractions unless the SDK is already a repo-wide standard.
- Do not add dependencies that force broad refactors across all Spring services unless the team has agreed on a platform-level change.
- Annotation-based libraries are acceptable only when they reduce noise without obscuring business behavior.
- Avoid utility libraries that become a second internal platform with unclear ownership.

## Performance Guidance

- Assume backend endpoints may sit on critical money-movement or auth paths. Optimize correctness first, then remove obvious avoidable work.
- Keep controllers and listeners non-blocking in behavior even if the implementation is synchronous. Offload long-running partner follow-up work to existing async patterns where appropriate.
- Avoid repeated remote lookups or serialization work inside loops.
- Be deliberate about Mongo query shape, index usage, and batch updates in migration scripts and background jobs.
- Cache only when staleness rules are clear. Auth key material and partner metadata can be cached, but expiry and refresh behavior must be explicit.
- Avoid large object logging or full payload cloning in hot paths.

## Forbidden Patterns

- Fat controllers that embed business logic, partner calls, or persistence updates
- Catch-all exception handlers that hide the original failure cause
- Logging secrets, tokens, biometrics, or full KYC payloads
- Reusing one provider DTO or status enum across unrelated partner integrations
- Silent retries in financial or auth flows without logs, limits, or idempotency guards
- Generic helper classes with unclear ownership such as `CommonUtils` growth for new domain logic
- Migration logic hidden inside runtime request handlers

## Backend KT Standard — Java Rules

Authority: standard-tier. Enforced at code review (Check 3 "Language standards"). See also `frameworks/spring-boot.md` for the Spring-specific companion rules (services interface+impl, ResultBuilder envelope, `@RequiredArgsConstructor` DI, Swagger/OpenAPI, `@Validated @ConfigurationProperties` config holders, filter-in-derived-query, and injected shared HTTP-client beans).

### 1. No empty lines inside a function

Function bodies read top-to-bottom as a single unit of work. An empty line inside a function signals "two unrelated things are happening here" — split the function instead of adding whitespace.

- Zero blank lines between the opening `{` and the closing `}` of a method body.
- The urge to insert a blank line for readability is a signal to extract a helper method.
- Blank lines between methods are still required (one line).
- Same rule inside lambdas / anonymous inner blocks.
- Applies to all method kinds: instance, static, default-interface, lambdas, constructors.
- No exception. If the body is long enough to "need" a blank line, the body is too long.

Wrong:

```java
public OrderResponse placeOrder(OrderRequest req) {
    User user = userRepository.findById(req.userId())
        .orElseThrow(() -> new NotFoundException("user"));

    Order order = new Order();
    order.setUser(user);
    order.setAmount(req.amount());

    Order saved = orderRepository.save(order);
    notificationService.notifyOrderPlaced(saved);
    return OrderMapper.toResponse(saved);
}
```

Right — extract helpers when the urge to blank-line is strong:

```java
public OrderResponse placeOrder(OrderRequest req) {
    User user = loadUser(req.userId());
    Order saved = persistOrder(user, req);
    notificationService.notifyOrderPlaced(saved);
    return OrderMapper.toResponse(saved);
}

private User loadUser(UUID userId) {
    return userRepository.findById(userId)
        .orElseThrow(() -> new NotFoundException("user"));
}

private Order persistOrder(User user, OrderRequest req) {
    Order order = new Order();
    order.setUser(user);
    order.setAmount(req.amount());
    return orderRepository.save(order);
}
```

Spotless / google-java-format does not enforce this — reviewers do.

### 2. Import order

A consistent import block makes diffs cleaner and merge conflicts rarer.

- Static imports first.
- One blank line.
- Non-static imports.
- No wildcard (`*`) imports — anywhere, ever. Static or non-static.
- Each section alphabetically ordered (case-sensitive, standard ASCII — same as IntelliJ default).
- Applies to production and test sources alike.

Wrong — wildcard, missing blank line, out of order:

```java
import java.util.*;
import java.time.Instant;
import com.example.order.OrderRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
```

Right:

```java
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.example.order.OrderRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
```

IntelliJ → Settings → Editor → Code Style → Java → Imports → set `Class count to use import with *` and `Names count to use static import with *` both to 999 so the IDE never collapses to `*`.

### 3. Parameter order: most specific first

A consistent parameter order makes overloads readable and prevents "which arg goes where" mistakes at call sites.

Order parameters from most identifying to least identifying:

1. Primary identifier — `id` (UUID / Long PK).
2. Secondary identifier — `email`, `username`, `phone`, external ref.
3. Domain values — names, amounts, statuses, dates.
4. Flags / options — booleans and enum modifiers.
5. Cross-cutting context — `Pageable`, `Locale`, `Authentication` last.

If two parameters tie on specificity, the one that uniquely points at a row in the database wins.

Wrong — flag before id, email before id, context mixed in:

```java
User updateProfile(boolean notify, String email, UUID id, String displayName);
List<Order> findOrders(Pageable pageable, OrderStatus status, UUID userId);
```

Right:

```java
User updateProfile(UUID id, String email, String displayName, boolean notify);
List<Order> findOrders(UUID userId, OrderStatus status, Pageable pageable);
```

Repository-style lookup — id beats email beats name:

```java
Optional<User> findUser(UUID id);
Optional<User> findUser(String email);
List<User> searchUsers(String email, String displayName, Pageable pageable);
```

- Applies to interface methods, impl methods, private helpers, static utilities, constructors.
- Records / DTOs follow the same order in their canonical constructor.
- When a method takes both an entity and its parent entity's id (`updateOrderItem(UUID orderId, UUID itemId, ...)`), order from outer to inner — same as URL path order.
- A `Params` object with fields in the wrong order has the same readability problem at construction sites.

### 4. Yoda notation in comparisons

Place the constant on the left of equality / inequality comparisons. A typo becomes a compile error instead of a silent assignment, and removes a class of NPE-on-`.equals` bugs.

- For literals, constants, and known-non-null references, write them on the left of `==`, `!=`, and `.equals(...)`.
- For `String`/object equality, use `"X".equals(value)` — never `value.equals("X")` (NPE when `value` is null).
- Applies in `if`, ternary, loop conditions, switch guards, `Stream.filter`, `assert*` calls.
- Numeric: `0 == count`, `MAX_RETRIES == attempts`, `null == ref`.

Wrong:

```java
if (count == 0) { ... }
if (status == OrderStatus.PENDING) { ... }
if (email.equals("admin@workspace.com")) { ... }   // NPE if email is null
if (user != null && user.getRole().equals("ADMIN")) { ... }
```

Right:

```java
if (0 == count) { ... }
if (OrderStatus.PENDING == status) { ... }
if ("admin@workspace.com".equals(email)) { ... }
if (null != user && "ADMIN".equals(user.getRole())) { ... }
```

Why a typo becomes a compile error:

```java
// Wrong-side: this compiles, silently assigns, always true
if (success = true) { ... }

// Yoda: this fails to compile — `true` is not assignable
if (true == success) { ... }
```

- Does not apply when both sides are variables (`a == b`).
- Does not apply to ordered comparisons (`<`, `<=`, `>`, `>=`) — keep `count < MAX_RETRIES` as-is.
- `Objects.equals(a, b)` is acceptable when either side may be null and you don't need short-circuit semantics — still apply Yoda for the constant case where it adds compile-time safety.

### 5. Null checks: `isNull(x)` / `nonNull(x)`, not `x == null`

Use `java.util.Objects.isNull` and `java.util.Objects.nonNull` (static-imported) for null checks. This is the established repo pattern — search the codebase and you will find it in `AdminKycServiceImpl`, `SilaTokenServiceImpl`, `KycFileAttachmentHandlerService`, `OccupationServiceImpl`, the migrations, and dozens of other services. Mixing `==`-style null checks with `isNull`-style checks fragments the reading surface for no benefit.

- Import statically: `import static java.util.Objects.isNull;` and `import static java.util.Objects.nonNull;`
- Use `isNull(user)` instead of `user == null`.
- Use `nonNull(user)` instead of `user != null`.
- Applies in `if`, ternary, `Stream.filter`, `assert*`, guard clauses.
- Combine naturally with §4 Yoda — `isNull(x)` already removes the wrong-side-assignment risk that Yoda guards against, so prefer `isNull` over `null == x`.
- Exception: `Optional` is preferred over null-checking when the API already returns one — `repo.findById(id).orElseThrow(...)` beats `User u = repo.findById(id).orElse(null); if (isNull(u)) { ... }`.
- For deep navigation chains, do not write `nonNull(a) && nonNull(a.getB()) && nonNull(a.getB().getC())` — refactor to `Optional.ofNullable(a).map(A::getB).map(B::getC)` or extract a helper.

Wrong:

```java
if (user == null) {
    return ResultBuilder.notFound(new DataError("user", "not found"));
}
if (token != null && token.isExpired()) {
    refresh();
}
return account != null ? account.getId() : null;
```

Right:

```java
import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;

if (isNull(user)) {
    return ResultBuilder.notFound(new DataError("user", "not found"));
}
if (nonNull(token) && token.isExpired()) {
    refresh();
}
return nonNull(account) ? account.getId() : null;
```

Right — composite guard (matches the `SilaTokenServiceImpl` style):

```java
if (isNull(accessToken) || isNull(expiry) || expiry.isBefore(Instant.now())) {
    refreshToken();
}
```

Right — prefer `Optional` over manual `isNull` when the API gives you one:

```java
// good
return userRepository.findById(userId)
    .orElseThrow(() -> new NotFoundException("user"));

// avoid — works, but adds a null hop the Optional already removed
User user = userRepository.findById(userId).orElse(null);
if (isNull(user)) {
    throw new NotFoundException("user");
}
```

### 6. Max 100 characters per line

Long lines force horizontal scrolling, break side-by-side diffs, and hide trailing logic.

- Hard limit: 100 characters per line, including indentation, for `.java`, `.kt`, `.sql`, `.yml`, `.properties`, and Markdown code fences in this repo.
- Imports and package declarations are exempt — they are auto-generated and breaking them obscures `grep`.
- Wrap method chains, long argument lists, string concatenation, SQL strings.
- Prefer extracting a local variable over wrapping a deeply nested expression.
- IntelliJ → Editor → Code Style → General → Hard wrap at 120 with Visual guides 120 so the right margin is visible while typing. Spotless / google-java-format wraps at 100 by default; stay under 100 when writing manually, the 120 ceiling is a hard backstop.
- Markdown tables with unavoidable long URLs / code samples are the only practical exception — keep prose lines ≤ 120.

Wrong:

```java
return orderRepository.findByUserIdAndStatusAndCreatedAtBetween(userId, OrderStatus.PENDING, start, end, pageable).map(OrderMapper::toResponse);
```

Right — wrap at logical boundaries:

```java
return orderRepository
    .findByUserIdAndStatusAndCreatedAtBetween(userId, OrderStatus.PENDING, start, end, pageable)
    .map(OrderMapper::toResponse);
```

Right — extract when the wrap still feels dense:

```java
Page<Order> orders = orderRepository.findByUserIdAndStatusAndCreatedAtBetween(
    userId, OrderStatus.PENDING, start, end, pageable);
return orders.map(OrderMapper::toResponse);
```

Wrong — long log line:

```java
log.info("placed order id={} userId={} amount={} currency={} status={} createdAt={}", id, userId, amount, currency, status, createdAt);
```

Right — break the format string at a space, never mid-token:

```java
log.info(
    "placed order id={} userId={} amount={} currency={} status={} createdAt={}",
    id, userId, amount, currency, status, createdAt);
```

### 7. Wrapped method signatures: closing `)` on its own line

When a method declaration or method call has parameters wrapped across multiple lines, the closing `)` and the trailing `{` sit on a new line — not on the line of the last parameter.

- Single-line signature → leave it alone.
- Wrapped signature → each parameter on its own line, closing `) {` (or `)` for a call) on its own line at the original indent.
- Same rule for constructors, lambdas with explicit `()`-grouped params, method invocations.
- The closing `)` aligns with the start of the declaration line (column 0 of the method's indent), not with the open paren.
- Do not wrap a 60-char declaration just to apply this layout — single-line stays single-line.
- If Spotless rewrites it on save, raise a follow-up to retune the formatter config — do not fight the formatter line by line.

Wrong — closing paren glued to last param:

```java
public ResponseEntity<Result<OrderResponse>> place(
        @AuthenticationPrincipal UUID userId,
        @Valid @RequestBody OrderRequest req) {
    return orderService.placeOrder(userId, req).toResponseEntity();
}
```

Right — `) {` on a new line:

```java
public ResponseEntity<Result<OrderResponse>> place(
        @AuthenticationPrincipal UUID userId,
        @Valid @RequestBody OrderRequest req
) {
    return orderService.placeOrder(userId, req).toResponseEntity();
}
```

Right — wrapped call:

```java
Page<Order> orders = orderRepository.findByUserIdAndStatusAndCreatedAtBetween(
    userId,
    OrderStatus.PENDING,
    start,
    end,
    pageable
);
```

Right — constructor:

```java
public OrderServiceImpl(
        UserRepository userRepository,
        OrderRepository orderRepository,
        NotificationService notificationService
) {
    this.userRepository = userRepository;
    this.orderRepository = orderRepository;
    this.notificationService = notificationService;
}
```

### 8. Prefer static imports for utility methods

When a method is used purely as a verb (`isNull(x)`, `assertThat(x)`, `mock(Foo.class)`), static-import it. Reading `isNull(user)` is shorter and matches how the code is meant to be read; `Objects.isNull(user)` adds a class prefix that carries no extra meaning at the call site.

- Prefer `import static foo.bar.Baz.method;` whenever the method is used as a stand-alone verb at the call site.
- Apply to (non-exhaustive):
  - `java.util.Objects.isNull` / `nonNull` / `requireNonNull` (see §5 — this is the canonical example, repo already follows this pattern).
  - `java.util.stream.Collectors.toList` / `toMap` / `groupingBy` / `joining`.
  - `java.util.Arrays.asList`.
  - `java.util.Collections.emptyList` / `emptyMap` / `unmodifiableList`.
  - Test DSLs: `org.assertj.core.api.Assertions.assertThat` / `assertThatThrownBy`, `org.mockito.Mockito.when` / `mock` / `verify` / `any`, `org.junit.jupiter.api.Assertions.*` (individually).
  - Constants used as verbs / values in expressions: `java.time.temporal.ChronoUnit.SECONDS`, `java.nio.charset.StandardCharsets.UTF_8`.
- Do not static-import when the method name would collide with another import in the same file. In that case keep the qualifier on the less-frequent caller, or pick the one whose intent is clearest unqualified.
- Do not static-import when the class prefix carries domain meaning at the call site. `OrderStatus.PENDING` is clearer than a bare `PENDING`; keep the type.
- Follow §2 (import order) — static imports go first, alphabetically, no wildcards.
- This rule defers to §2: even when static-importing is preferred, never use `import static foo.Bar.*;` to bring in a whole namespace.

Wrong — qualified at every call site:

```java
import java.util.Objects;
import java.util.stream.Collectors;

if (Objects.isNull(user)) { ... }
List<String> ids = orders.stream()
    .map(Order::getId)
    .collect(Collectors.toList());
```

Right — static imports, names read like verbs:

```java
import static java.util.Objects.isNull;
import static java.util.stream.Collectors.toList;

if (isNull(user)) { ... }
List<String> ids = orders.stream()
    .map(Order::getId)
    .collect(toList());
```

Right — test DSL (matches the AssertJ + Mockito pattern already in this repo):

```java
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Test
void placeOrder_returns404_whenUserMissing() {
    when(userRepository.findById(userId)).thenReturn(Optional.empty());

    Result<OrderResponse> result = service.placeOrder(userId, req);

    assertThat(result.isSuccess()).isFalse();
    assertThat(result.getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
}
```

Exception — name collision across packages, keep the qualifier:

```java
// Both libraries expose a top-level `assertThat` — static-importing both is ambiguous.
import static org.assertj.core.api.Assertions.assertThat;
import org.hamcrest.MatcherAssert;   // keep qualified

@Test
void demo() {
    assertThat(user.getName()).isEqualTo("alice");                 // AssertJ (preferred, static-imported)
    MatcherAssert.assertThat(user.getEmail(), endsWith("@workspace"));  // Hamcrest (qualified — no collision)
}
```

Exception — name collision inside the same file forces qualification on one side:

```java
// java.util.Date and java.sql.Date both exist; static-importing helpers from one
// while qualifying the other is fine, but do not static-import both.
import java.util.Date;
import java.sql.Date as SqlDate;   // not valid in Java; use fully-qualified usage instead

// Right — keep the less-common one fully qualified at the use site:
import java.util.Date;

void example() {
    Date now = new Date();
    java.sql.Date dob = java.sql.Date.valueOf(LocalDate.of(1990, 1, 1));
}
```

Exception — class prefix carries meaning, keep it:

```java
// Wrong — bare PENDING loses the enum type and reads as a free-floating constant.
import static com.example.order.OrderStatus.PENDING;
if (PENDING == status) { ... }

// Right — the enum prefix is documentation.
if (OrderStatus.PENDING == status) { ... }
```

Notes:

- IntelliJ → Settings → Editor → Code Style → Java → Imports → add `java.util.Objects`, `java.util.stream.Collectors`, `org.assertj.core.api.Assertions`, `org.mockito.Mockito`, `org.mockito.ArgumentMatchers` to *Packages to Use Import with '*'* with the count set high (§2) — this gives you the static-import suggestion on auto-complete without ever expanding to a wildcard.
- When introducing a new static import to a file, also follow §2: sort alphabetically and keep the blank line between the static block and the non-static block.

### 9. String blank checks: `StringUtils.isBlank` / `isNotBlank`, not manual null/empty

Use `org.apache.commons.lang3.StringUtils.isBlank` and `isNotBlank` (static-imported) for String emptiness and blank checks. Apache Commons Lang3 is already on the build, and the codebase already uses it (`TrackingSessionServiceImpl` static-imports `isBlank`). A manual `s == null || s.isEmpty()` misses whitespace-only strings, repeats the same idiom inconsistently across services, and re-introduces the wrong-side-null risk §4/§5 exist to remove.

- Import statically: `import static org.apache.commons.lang3.StringUtils.isBlank;` and `import static org.apache.commons.lang3.StringUtils.isNotBlank;` (see §8).
- Use `isBlank(value)` instead of `value == null || value.isEmpty()` and instead of `value == null || value.trim().isEmpty()`.
- Use `isNotBlank(value)` instead of `value != null && !value.isEmpty()`.
- `isBlank` treats `null`, `""`, and whitespace-only (`"   "`) all as blank — this is almost always the intent for user-supplied or config-supplied strings. When you genuinely mean "empty but not whitespace", use `isEmpty`/`isNotEmpty` from the same class and say so in a comment.
- Composes with §5: for a String, prefer `isBlank(s)` over `isNull(s) || s.isEmpty()`. Reserve `isNull/nonNull` (§5) for non-String references.
- Applies in `if`, ternary, `Stream.filter`, guard clauses, `assert*`.
- Follow §2 import order and §8 static-import preference — `StringUtils.*` is never wildcard-imported.

Wrong — manual null/empty, misses whitespace, inconsistent:

```java
if (code == null || code.isEmpty()) {
    return ResultBuilder.badRequest(TrackingDataErrors.codeRequired());
}
if (domain != null && !domain.trim().isEmpty()) {
    cookie.setDomain(domain);
}
return name == null || name.isEmpty() ? "guest" : name;
```

Right — `StringUtils.isBlank` / `isNotBlank`, whitespace-safe:

```java
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.isNotBlank;

if (isBlank(code)) {
    return ResultBuilder.badRequest(TrackingDataErrors.codeRequired());
}
if (isNotBlank(domain)) {
    cookie.setDomain(domain);
}
return isBlank(name) ? "guest" : name;
```

Right — composing with §5 (String vs non-String):

```java
// String → StringUtils
if (isBlank(pepper)) { ... }

// non-String reference → Objects (§5)
if (isNull(trackingCode)) { ... }
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards") alongside §5 (`isNull`/`nonNull`) and §8 (static imports).

### 10. No `Assert.*` for input validation — throw an explicit, handleable exception

Spring's `org.springframework.util.Assert` (and Guava `Preconditions`) read as a one-liner guard, but they are the wrong tool for validating inputs a caller can actually hit. `Assert` reads as "this can never happen" — an internal invariant — so using it on a method argument hides that the value is caller-controlled, and it throws a generic `IllegalArgumentException`/`IllegalStateException` with no way for the caller to tell *which* check failed. Validate caller-controlled inputs with an explicit `if` + a thrown, documented exception so the contract is visible and the caller can catch it.

- For argument null/blank guards, write the explicit throw and compose §5 (`isNull`) / §9 (`isBlank`):
  - `if (isNull(data)) { throw new IllegalArgumentException("data must not be null"); }`
- Reserve `Assert.*` for genuinely unreachable internal state — and even then, an explicit throw is clearer. Do not reach for `Assert` to validate method parameters, request fields, or config a caller supplies.
- Bean-level config validation belongs on the `@Validated @ConfigurationProperties` holder (`frameworks/spring-boot.md` §6) as `@NotBlank`/`@Size`/custom constraints — not an `Assert` in a consumer's `@PostConstruct`.
- Expected, recoverable validation failures inside a service flow do not throw at all — they return through the `ResultBuilder` envelope (`frameworks/spring-boot.md` §2). `Assert` is never the path for those.
- `@throws` on the method Javadoc documents every exception the guard can raise, so the caller knows what to handle.

Wrong — `Assert` on caller-controlled inputs (generic, reads as "impossible", caller can't distinguish):

```java
public static String hmacSha256Hex(byte[] data, byte[] key) {
    Assert.notNull(data, "data must not be null");
    Assert.notNull(key, "key must not be null");
    return computeHmac(data, key);
}
```

Right — explicit throws the caller can handle, composed with §5:

```java
public static String hmacSha256Hex(byte[] data, byte[] key) {
    if (isNull(data)) {
        throw new IllegalArgumentException("data must not be null");
    }
    if (isNull(key)) {
        throw new IllegalArgumentException("key must not be null");
    }
    return computeHmac(data, key);
}
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

### 11. Keep diffs minimal — no drive-by reformatting

A feature or fix PR changes only the lines its behaviour requires. Re-wrapping a one-liner, re-indenting a boolean chain, re-spacing a lambda, or shuffling blank lines in code you did not functionally touch buries the real change, forces every reviewer to mentally diff out the noise, and is exactly what produces "revert this formatting" / "changes not required, please revert" review comments.

- Touch a line only when its behaviour changes. If a hunk is whitespace- or layout-only, drop it before committing.
- Your IDE/formatter reformatting neighbouring lines on save is not a reason to ship those hunks — revert them.
- Whitespace-only and pure-reformat changes to otherwise-untouched files in a behaviour PR are rejected.
- The lines you *are* already changing must still match the layout standards (§1, §2, §6, §7) — fix those, never their untouched neighbours.
- A file that genuinely needs reformatting gets its own clearly-labelled formatting-only commit/PR, reviewed as such.

Wrong — a 2-line behaviour change that also re-wraps and re-indents untouched neighbours (every extra hunk draws a "revert"):

```java
// only the ownership check was needed, but the diff also reformats the .max() and the if-condition
.max((a, b) -> compare(a.getLowerLimit(), b.getLowerLimit()));   // was (a,b) — pure reformat
if (
    remainingBalance.getValue().compareTo(BigDecimal.ZERO) != 0   // re-wrapped untouched condition
        && lessThan(remainingBalance, lowerLimit)
```

Right — change only the behaviour lines; leave the surrounding layout exactly as it was.

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

### 12. Exclude PII and secrets from `toString` / logging

A DTO, entity, event message, or request/response that carries personally-identifiable or secret data — email, phone number, full name, address, document/KYC number, password, token, OTP, a plaintext tracking/verification code, short links that embed one — must keep those fields out of any generated `toString()`. With Lombok, annotate each such field `@ToString.Exclude` (import `lombok.ToString.Exclude` so it reads as `@Exclude`); never let a `@Data`/`@ToString` class emit them. The reason is concrete: these objects get logged (directly, in a Kafka error, in an exception message, in a `log.info("... {}", event)`), and a single un-excluded field leaks PII/secrets into log aggregation where it is retained and searchable.

- Annotate every PII/secret field `@ToString.Exclude`; leave non-sensitive fields (ids, enums, types, counts, outcomes) in `toString` for debuggability.
- Log identifiers and outcomes, never the sensitive values: `log.info("tracking.sms_dispatched txnId={} provider={} outcome={}", ...)` — not the phone, name, or code.
- Exception messages name *which* field was invalid, never its value (composes with §10).
- The same field set must also be excluded from any analytics/event payload that is not the intended sink.

Wrong — sensitive fields land in `toString` and get logged:

```java
@Data
public class TrackingCodeCreatedEventMessage {
    private String txnId;
    private String recipientPhone;        // PII -> toString -> log
    private String trackingCodePlaintext; // secret -> toString -> log
}
```

Right — exclude PII/secret fields; keep ids in `toString`:

```java
@Data
public class TrackingCodeCreatedEventMessage {
    private String txnId;
    @ToString.Exclude private String recipientPhone;
    @ToString.Exclude private String trackingCodePlaintext;
}
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards") and security-review for any PII/secret surface.

### 13. Structured logging — shared message constants, keyed reasons, redacted PII

Service logs are operational telemetry, not prose. A failure/outcome log line must be a **stable, greppable event** with structured key=value fields — not an ad-hoc interpolated sentence that drifts per call site. Define the message template once as a `private static final String LOG_*` constant, log the variable part as **placeholder args** (`{}`), express the outcome/reason as a small set of constants (`OUTCOME_*` / a `"snake_case_reason"` token), and **never** put PII or secrets in the line (use a `REDACTED` sentinel or a one-way hash helper).

- One `LOG_<EVENT>` constant per event, reused at every site that emits it — so `grep tracking.status_viewed` finds them all and the field shape is identical.
- Pass the reason/outcome as an argument, not by string-concatenating it into the message: `log.warn(LOG_STATUS_VIEWED_FAIL, "txn_not_found")`, not `log.warn("status view failed: txn not found for " + id)`.
- Redact PII/secrets at the log boundary — `REDACTED` constant, or a hash helper (`txnHash(...)`). Composes with §12.
- Pick the level by audience: expected client-driven failures `warn`, success/normal flow `info`/`debug`.

Wrong — ad-hoc, unkeyed, leaks the id, not greppable:

```java
log.info("status view failed because txn " + txnId + " was not found");
```

Right — shared constant, keyed reason, redacted:

```java
private static final String LOG_STATUS_VIEWED_FAIL = "tracking.status_viewed outcome={} txnId=REDACTED";
...
log.warn(LOG_STATUS_VIEWED_FAIL, "txn_not_found");
```

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

### 14. Custom exceptions extend the project base exception, not raw `RuntimeException`

A domain/utility exception must extend the shared base `com.example.api.common.exceptions.AppException` (not bare `RuntimeException`/`IllegalStateException`), so it carries the uniform `HttpStatus` + error-enum/`DataError` payload the global handler maps to a `ResultBuilder` response — one consistent error contract across the service. Extending raw `RuntimeException` bypasses that mapping and yields an opaque 500 with no structured body.

- New exceptions `extends AppException`; call `super(<HttpStatus>, <ErrorEnum>, params…)` per the base constructor (follow an existing one such as `TransactionAbortException` as the reference shape).
- Composes with §10: validate caller inputs by throwing an explicit, *handleable* exception — and that exception should be a `AppException` subtype.
- A genuinely internal/unrecoverable invariant may still use `IllegalStateException`, but anything a caller or the HTTP layer can surface goes through `AppException`.

Authority: standard-tier. Enforced at code review (Check 3 "Language standards").

<<<END>>>

<<<FILE .claude/standards/languages/typescript.md>>>
# TypeScript

Status: company-customizable standard

Used in:

- `connector-service`
- `admin-app`
- `web-app`

This standard covers both NestJS backend code and React-based frontend code in this repo. Teams should refine it to fit shared expectations without erasing the different needs of service and app code.

## Naming Conventions

- File names should follow the local project style that already exists:
  - kebab-case for NestJS service, DTO, schema, and module files
  - PascalCase or feature-based file names where the frontend already does so for React components
- Class names should use PascalCase and include the domain role, such as `MuthootPaymentService`, `AnalyticsManager`, `LockedAccountsTable`.
- Interfaces and types should have meaningful domain names. Prefixing with `I` is acceptable only where it is already established in that project, such as `IUserProfile`.
- DTO, schema, repository, and controller names should be explicit about the integration or domain they represent.
- Hooks, helpers, and utilities should describe business intent, not just technical mechanism. Prefer `useExchangeRateHandler` over `useData`.
- Avoid abbreviations that are not already normal in the repo’s business language.

## Structure Preferences

- Keep code grouped by feature or domain, not by low-level primitive type alone.
- In NestJS:
  - modules define boundaries
  - services own workflow logic
  - controllers expose transport edges
  - DTOs validate and shape contracts
  - repositories isolate persistence
  - queue and Kafka integration code lives in clear integration-focused folders
- In React apps:
  - pages or routes compose features
  - shared UI belongs in reusable component areas
  - API client code, store code, analytics code, and validation logic should not be mixed into view files unless the behavior is truly tiny
- Keep vendor-specific logic separated from product logic. For example, analytics vendors and payment partners should stay behind shared managers or service wrappers.
- Prefer additive change in event payloads and API adapters rather than broad rewrites of existing shapes.

## Error Handling Rules

- Do not throw raw strings.
- Convert external-service failures into typed or clearly classified errors before they escape a module boundary.
- NestJS services should distinguish between:
  - validation failures
  - transport failures
  - partner business failures
  - unexpected internal failures
- Frontend code should degrade gracefully for optional integrations like analytics. A vendor failing to initialize should not take down the app shell.
- Async operations must have explicit failure handling. Unawaited promises are only acceptable when the fire-and-forget behavior is intentional and documented by the call site.
- When wrapping errors, preserve the useful root message or cause so debugging stays possible.
- Never expose secrets, full provider payloads, or sensitive user attributes in thrown client-visible errors.

## Logging Rules

- Backend TypeScript code should use the project logging layer already in place rather than ad hoc `console.log`.
- Frontend logging should route through the local logger abstraction when one exists, and should stay sparse in user-facing bundles.
- Log integration lifecycle events with identifiers that help operations trace a flow:
  - transaction id
  - partner transaction number
  - queue job id
  - webhook reference
- Avoid logging large SOAP, REST, or analytics payloads unless redaction is explicit and the verbosity level is appropriate.
- Debug logs are fine for queue scheduling, retry decisions, and provider response interpretation.
- Error logs should explain whether work failed permanently, is being retried, or was safely ignored.

## Testing Expectations

- For NestJS modules, test:
  - DTO validation
  - service success and failure paths
  - repository interactions where state changes matter
  - queue and retry behavior for long-running provider workflows
- For React apps, test:
  - critical state transitions
  - form validation and submission behavior
  - analytics or provider wrappers when they transform important data
  - auth and guarded navigation behavior where relevant
- Integration-heavy changes should include replay or duplicate-delivery coverage when queues, webhooks, or idempotent APIs are involved.
- Keep tests close enough to the domain to explain intent. Over-mocking that hides the business behavior is discouraged.
- If a change touches payments, auth, webhooks, or event handling, a simple snapshot or render test is not enough.

## Dependency Rules

- Prefer the frameworks and libraries already standard in each project:
  - NestJS patterns in `connector-service`
  - React plus existing state and validation choices in the frontend apps
- New dependencies need a clear reason that the current stack cannot satisfy cleanly.
- Avoid adding overlapping libraries for:
  - HTTP clients
  - form management
  - validation
  - state management
  - date handling
  unless the project has explicitly decided to migrate.
- Browser-only vendor SDKs should stay in isolated client-only modules.
- Backend provider SDKs should sit behind interfaces or service wrappers so the domain layer is not tied directly to SDK details.

## Performance Guidance

- Keep serialization and transformation work close to boundaries, not repeated across multiple layers.
- Lazy-load optional vendor SDKs in frontend apps when that pattern already exists, especially for analytics and behavior-capture tools.
- Avoid unnecessary rerenders caused by oversized global state or broad selectors.
- For backend queues and partner adapters, be explicit about concurrency, retry limits, and dedupe assumptions.
- Prefer incremental payload changes over replacing large objects in stores when only a small part changes.
- Avoid repeated parsing, repeated environment reads, or repeated config construction in hot code paths.

## Forbidden Patterns

- `any` as the default escape hatch for domain code
- Business logic buried in controllers, React pages, or queue processor glue code
- Direct SDK calls spread across feature code when a shared adapter already exists or is warranted
- Silent promise rejection or intentionally ignored async failures without comment and logs
- Client-visible error strings that expose internal endpoints, tokens, or provider secrets
- Broad utility folders becoming the default home for new business logic
- Copy-paste DTOs or response mappers for multiple providers without extracting a deliberate shared contract

<<<END>>>

<<<FILE .claude/standards/languages/javascript.md>>>
# JavaScript

Status: company-customizable standard

Used in:

- repo config and build tooling files
- service-local database maintenance scripts under `db_scripts`
- a small number of utility or test helper scripts

This standard is intentionally narrow. JavaScript in this repo is not the primary application language. It exists mostly for tooling and operational scripts, so the standard should optimize for safety and clarity rather than flexibility.

## Naming Conventions

- Script files should be named for the operational action they perform, for example `populate_login_provider.js` or `update_wallet_name_and_balance.js`.
- Config file names should follow the underlying tool’s standard naming convention rather than a custom repo convention.
- Variables in maintenance scripts should use descriptive names tied to the data change being made.
- Collection names, migration markers, and audit-log fields should be explicit and readable because these scripts may be reviewed during incidents.

## Structure Preferences

- Keep JavaScript limited to:
  - build and tool configuration
  - migration and maintenance scripts
  - very small compatibility scripts when TypeScript or Java would add unnecessary friction
- Maintenance scripts should be linear and readable:
  - connect
  - define target records
  - apply update
  - print counts
  - record execution metadata
- Prefer multiple small scripts over one huge script with branching behavior.
- If a script becomes part of product runtime logic, it should probably move into the primary language of that project instead.

## Error Handling Rules

- Operational scripts must fail loudly on unsafe conditions.
- Guard conditions should be explicit before destructive or high-impact updates run.
- Wrap audit-log insertion or secondary bookkeeping separately so a logging failure does not hide the primary data-change result.
- Print useful counts and identifiers on success and failure.
- Config files should stay minimal and not invent custom recovery logic unless the tool requires it.
- Do not catch and ignore exceptions in data-change scripts.

## Logging Rules

- Script output should be concise, operational, and copy-paste friendly for change records.
- Always log:
  - what collection or dataset is being touched
  - how many records matched
  - how many records changed
  - whether execution metadata was written
- Never print credentials or full document contents unless the script is explicitly built for offline local inspection and reviewed for safety.
- Use stable message wording so operators can compare repeated runs across environments.

## Testing Expectations

- Config changes should be verified through the owning tool’s standard checks where possible.
- Data scripts should be reviewed with a dry-run mindset:
  - confirm query scope
  - confirm update shape
  - confirm rerun behavior
  - confirm audit logging
- When a script changes non-trivial business data, attach representative before-and-after examples in review notes or companion docs.
- If JavaScript is used for app-adjacent logic instead of pure config or scripting, it should follow the testing expectations of the owning project.

## Dependency Rules

- Do not add general-purpose runtime dependencies to support one-off maintenance scripts unless absolutely necessary.
- Prefer the environment’s existing shell, database shell, or project tooling before adding another Node package.
- Config files should only depend on packages already chosen by the owning project.
- If a JavaScript script requires multiple helpers, that is a signal to consider moving it into a better-supported implementation path.

## Performance Guidance

- Maintenance scripts should optimize for predictable blast radius, not raw speed.
- Batch updates are preferred when they are idempotent and easy to reason about.
- Avoid loading full result sets into memory when a direct update or cursor-based approach will do.
- Expensive scans should be justified by one-time operational value and paired with clear scope filters.
- For build config, prefer simple deterministic configuration over dynamic logic that makes builds harder to reason about.

## Forbidden Patterns

- Hard-coded production credentials or copied secrets in scripts
- Multi-purpose “do everything” maintenance scripts with runtime flags that are easy to misuse
- Silent partial failure where some collections are updated and the script still reports success
- Unbounded data rewrites without matched-count logging
- Leaving temporary debug prints of real records, tokens, or PII in committed scripts
- Growing JavaScript into a second main application layer when a primary project language already exists

<<<END>>>

<<<FILE .claude/standards/languages/dart.md>>>
# Dart

Status: company-customizable standard

Used in:

- `mobile-app`
- `mobile-app/packages/design_system`

This standard is for the Flutter mobile and web app code in this repo. It follows the current structure of entrypoint flavors, DI via `get_it`, generated models, shared design-system code, and bloc or cubit driven state.

## Naming Conventions

- File names should remain snake_case.
- Class, enum, extension, and typedef names should use PascalCase.
- Variables, parameters, and methods should use lowerCamelCase.
- Widget class names should describe UI purpose, not just appearance. Prefer `HomeQuickActionsWidget` over `BlueCard`.
- Cubit, bloc, state, and event names should follow the existing family naming so related files are easy to trace.
- Generated files must keep their generated suffix patterns such as `.g.dart` and `.freezed.dart`.
- Flavor entrypoints should keep the established `main_<env>.dart` naming scheme.

## Structure Preferences

- Keep feature-first structure where possible:
  - feature views and widgets
  - feature state management
  - feature models
  - shared utilities only when reuse is proven
- Shared UI primitives belong in the design system or established shared component areas, not copied into each feature.
- App bootstrap code should remain in the existing startup and environment layers rather than spreading initialization across random widgets.
- Platform-specific integrations such as Firebase, Smartlook, CleverTap, PostHog, Plaid, and local auth should stay behind utility or manager classes.
- Business logic should not live inside large widget build methods. Move it into cubits, blocs, services, or helpers with clear ownership.
- Generated API or serialization code should remain derived from source models, not hand-edited.

## Error Handling Rules

- Failures from network, analytics, auth, and device integrations should be classified before they reach UI state.
- Catch exceptions at integration boundaries and convert them into domain or presentation-friendly outcomes.
- Global error capture is appropriate for crash reporting, but local flows still need explicit recovery behavior.
- Do not swallow errors in startup, payment, auth, or secure-storage flows.
- UI error states should be intentional and testable rather than hidden behind fallback null checks.
- If a vendor SDK failure is non-critical, record it and continue in a degraded mode instead of letting initialization partially succeed with unknown state.

## Logging Rules

- Use the project’s established logging and analytics utilities instead of scattered `print` statements in production code.
- Logs should help trace environment bootstrap, auth state, network failures, and feature gating without exposing secrets.
- Do not log OTPs, tokens, biometric material, secure-storage contents, or raw KYC payloads.
- Debug logging is acceptable around initialization and feature flags in dev-oriented paths, but it should not flood release logs.
- When vendor SDK setup fails, log both the affected integration and whether the app can safely continue.

## Testing Expectations

- Add tests for blocs, cubits, and other state units when they branch on business logic.
- Widget tests should cover important UI state transitions, not just static rendering.
- Shared design-system widgets should have focused tests when behavior or theming logic is non-trivial.
- Serialization and codegen-backed models should be validated when changing API contracts or persistence assumptions.
- Startup and environment-sensitive flows should have smoke coverage when changes affect initialization order or platform behavior.
- Analytics and vendor wrappers should be tested when they transform event payloads, merge identity state, or gate behavior by platform or environment.

## Dependency Rules

- Prefer the packages already established in the app architecture before adding another overlapping solution.
- New dependencies must fit the existing style for:
  - state management
  - networking
  - dependency injection
  - analytics
  - serialization
- Do not add a package that bypasses the existing design system or startup architecture without team agreement.
- Vendor SDKs should stay wrapped behind local utilities so feature code is not coupled directly to each package API.
- If a dependency requires invasive platform setup, document the owning integration and test path before merging.

## Performance Guidance

- Keep widget rebuild scope tight. Large screens with dashboards, charts, and animated sections should not rebuild unnecessarily.
- Avoid expensive synchronous work during startup unless it is required to establish a safe app state.
- Lazy-initialize optional integrations and heavy tooling when the environment and feature flags allow it.
- Be cautious with large lists, charts, and animated dashboards. Prefer pagination, virtualization, or segmented state updates where appropriate.
- Avoid repeated secure-storage, env, or shared-preferences reads inside hot UI paths when a cached value is sufficient and safe.
- Generated model conversions and network parsing should be efficient and centralized rather than repeated ad hoc in widgets.

## Forbidden Patterns

- Business logic embedded directly inside widget trees or `build` methods
- Direct vendor SDK calls scattered through feature widgets when a utility or manager already exists or should exist
- Checking `null` everywhere as a substitute for modeling state explicitly
- Logging secrets, OTPs, device tokens, or user-sensitive documents
- Editing generated files by hand
- Introducing a second state-management style for a single feature without a clear migration plan

<<<END>>>

<<<FILE .claude/standards/languages/git.md>>>
# Git Standards

Commit and branch discipline for this monorepo.

## Commit Message Format

Base format is [Conventional Commits](https://www.conventionalcommits.org/).

### Rule

- If the current branch name starts with a ticket identifier (e.g. `PROJ-123`, `PROJ-123-add-beneficiary`), use:

  ```
  <TICKET> (<type>)(<scope>): <short description>
  ```

  - `<scope>` is **required** when the commit is bounded to one project (service or app) — use the project directory name (e.g. `account-service`, `web-app`, `connector-service`)
  - `<scope>` is `agentic` for repo-wide agentic setup commits (`.claude/`, `.vibe/`, root `AGENTS.md`, `CLAUDE.md`, root config)
  - `<scope>` may be omitted only when the change is genuinely cross-cutting and small (rare)

  Examples:

  - `PROJ-123 (feat)(account-service): add beneficiary detection by country`
  - `PROJ-123 (chore)(agentic): tighten build-commit secret scan`

- Otherwise, use plain Conventional Commits:

  ```
  <type>(<scope>): <short description>
  ```

  Example: `feat(account-service): add beneficiary detection by country`

### Branch → Ticket Detection

A branch is treated as ticketed when its name matches `^[A-Z][A-Z0-9]+-\d+`. Examples:

- `PROJ-123` → ticket is `PROJ-123`
- `PROJ-123-add-beneficiary` → ticket is `PROJ-123`
- `feat/PROJ-123-add-beneficiary` → ticket is `PROJ-123`
- `main`, `feature/cleanup`, `fix-typo` → no ticket; use plain Conventional Commits

When the branch matches the ticket pattern anywhere, extract the first match as the ticket.

## Allowed Types

- `feat` — new user-facing feature
- `fix` — bug fix
- `refactor` — restructure without behavior change
- `perf` — performance change
- `test` — tests only
- `docs` — docs only
- `build` — build system, Gradle, npm, Flutter, Docker
- `ci` — CI config
- `chore` — repo housekeeping
- `style` — formatting only, no logic
- `revert` — reverts a previous commit

## Subject Rules

- subject line max length: **72 characters**
- imperative mood (`add`, `fix`, `remove`, not `added`, `fixes`, `removed`)
- no trailing period
- lowercase after the colon unless the first word is a proper noun
- scope is the affected service or app when relevant: `account-service`, `userdata-api`, `transaction-service`, `notification-service`, `authentication-api`, `couponcode-service`, `connector-service`, `web-app`, `admin-app`, `mobile-app`

## Body — Not Used

Commits are **subject-only**. Do not add a body.

- put everything needed into the subject line (keep it ≤72 chars, imperative)
- if a change is too complex to summarize in one subject line, it is too big — split it into smaller commits
- motivation/context belongs in the PR description, `RECAP.md`, or the ticket — not the commit body

## Footer — Not Used (one exception)

Do not add a footer or any trailer line. The **only** permitted footer is the Conventional Commits breaking-change marker, because it is semantically required:

- `BREAKING CHANGE: <explanation>`

No `Refs:`, no `Reverts:`, no `Co-Authored-By` (human or AI), no other trailers.

## Forbidden

- `🤖 Generated with Claude Code`, `Generated with Claude`, `Created with Claude`, `Made with Claude`
- any `Co-Authored-By` trailer (including `Co-Authored-By: Claude`) — commits are subject-only
- a commit body (other than the lone `BREAKING CHANGE:` footer exception above)
- emoji prefixes on the subject line (gitmoji style)
- WIP or temporary subjects on shared branches (`wip`, `tmp`, `asdf`, `fix stuff`)
- bundling unrelated changes into one commit
- amending shared commits already pushed (use a new commit)

## Examples

All commits are a single subject line (no body, no trailer).

Ticketed branch `PROJ-456-fix-beneficiary-page-index`:

```
PROJ-456 (fix)(transaction-service): clamp page index in /transaction/beneficiary
```

Non-ticket branch `feature/sncl-card-received-fix`:

```
fix(account-service): populate clientId from JWT on /sncl-card/received
```

Plain refactor:

```
refactor(transaction-service): extract MongoConnectionFactory
```

Breaking change (the lone permitted footer):

```
feat(userdata-api)!: expose country at top level of profile response

BREAKING CHANGE: userOnboarding.country moves to a top-level country field
```

## Quick Checklist Before Committing

- branch name checked for ticket prefix
- subject ≤72 chars, imperative, no period
- type is in the allowed list
- scope set to the affected service or app when one dominates
- subject-only: no body, no trailer (no `Co-Authored-By`), no footer except a required `BREAKING CHANGE:`
- no secrets staged
- only files relevant to this change staged
- pre-commit hooks pass; do not use `--no-verify`

<<<END>>>

<<<FILE .claude/standards/frameworks/spring-boot.md>>>
# Spring Boot

Status: company-customizable standard

Used in:

- `account-service`
- `authentication-api`
- `couponcode-service`
- `notification-service`
- `transaction-service`
- `userdata-api`

This standard is for the Spring Boot services in this repo. It should be customized to match the team’s preferred level of strictness while preserving the service boundaries and integration patterns already in use.

## Module or Component Structure

- Prefer domain-first packages with clear technical substructure inside each domain:
  - controllers
  - services
  - repositories
  - models and DTOs
  - mappers
  - config
- Keep integration-heavy code in explicit boundaries such as:
  - `restclients/`
  - `kafka/`
  - `webhooks/`
  - `migrations/`
  - `jobs/` or scheduler packages
- Controllers should stay as transport edges only.
- Services should own domain workflows, provider orchestration, and state transitions.
- Repositories should stay persistence-focused and should not contain business branching.
- Shared helpers are acceptable when they are narrow and stable, but new domain behavior should not default into generic utility packages.

## State Management Guidance

- Spring services should treat persistence-backed domain state as the source of truth.
- Workflow state such as transaction progression, KYC progression, or payout status should be modeled explicitly in service and FSM layers instead of inferred from scattered flags.
- If multiple async sources can update the same entity, document precedence between:
  - synchronous API writes
  - Kafka events
  - webhook callbacks
  - schedulers or retry jobs
- Do not let provider transport statuses become the only state model. Map them into local domain states intentionally.

## Routing Guidance

- Route layout should reflect audience and scope:
  - user-facing controllers
  - admin controllers
  - internal controllers
  - webhook endpoints
  
- Keep base paths stable and domain-oriented.
- New endpoints should land in the service that owns the data and business rule, not the service that merely has a nearby HTTP stack.
- Internal endpoints should be clearly separated from public or user-facing ones, both in path design and security configuration.
- Webhook routes should be isolated and easy to audit.

## Validation Patterns

- Validate request DTOs at the edge with bean validation and explicit request models.
- Add service-layer guard checks when validation depends on authenticated context, ownership, workflow state, or cross-entity rules.
- Provider callbacks and internal events should still be validated even when they originate from trusted systems.
- Validation that protects money movement, auth scope, or data ownership should be duplicated at the correct boundary rather than assumed from an upstream caller.
- When a request is rejected intentionally, return a domain-appropriate response shape instead of relying on a generic unhandled exception.

## API Boundary Rules

- Controllers expose contracts. Services own decisions. Repositories own storage.
- Downstream provider SDKs and REST clients should not leak raw transport models into controllers unless that contract is intentionally externalized.
- Internal service-to-service calls should use dedicated DTOs or contract models rather than reusing public request types blindly.
- Kafka listeners and webhook handlers are boundary adapters and should delegate quickly to service logic.
- Migration scripts and background jobs must not bypass core business rules unless the exception is deliberate and documented.
- If a change touches an API boundary, review its effect on:
  - auth
  - idempotency
  - event publication
  - persistence shape

## Testing Patterns

- Controller tests should cover:
  - request validation
  - auth and scope behavior
  - expected response shape
- Service tests should cover:
  - success path
  - invalid state path
  - provider or downstream failure path
  - duplicate or replay behavior where relevant
- Add integration tests when behavior depends on security config, application wiring, profile config, Kafka serialization, or persistence behavior.
- Webhook and event-driven flows should include replay and out-of-order delivery coverage for risky domains.
- Migration logic should be tested against representative data states when the migration changes money, identity, or ownership data.

## Anti-Patterns to Avoid

- Fat controllers with embedded business logic
- Repository methods that implement workflow policy
- Public, admin, internal, and webhook routes mixed together without clear boundary intent
- Provider-specific logic copied into multiple services without a clear owner
- Silent retries or swallowed exceptions in financial or auth-sensitive flows
- Validation only at the UI or caller layer for security-critical rules

## Backend KT Standard — Spring Boot Rules

Authority: standard-tier. Enforced at code review (Check 4 "Framework standards"). See also `languages/java.md` for the language-level companion rules (no blank lines in function bodies, import order, parameter order, Yoda comparisons, 100-char line cap, wrapped signature layout, `isNull`/`nonNull`, `StringUtils.isBlank`, explicit-exception input validation over `Assert`, and minimal-diff / no drive-by reformatting).

### 1. Services: interface + impl, with Javadoc

Every service is split into a public interface and a package-private implementation. The interface is the contract; the impl is the wiring. Callers depend on the interface, never on the impl.

- For every service, create two files:
  - `FooService` — public interface.
  - `FooServiceImpl` — `@Service` class implementing it.
- Javadoc lives on the interface, not the impl. The contract is what callers and reviewers read.
- Once the public method body is complete, extract private helpers in the impl whenever the "no blank lines in function bodies" rule (see `languages/java.md`) would otherwise force a blank.
- Every private helper also gets Javadoc — short, focused on why the helper exists and what it returns.
- Impl class is package-private (`class OrderServiceImpl`, not `public class`). Only Spring and the same package construct it. Callers from other packages depend on the interface.
- Public interface methods do not need "see interface" Javadoc on the impl — `@Override` already links them.
- Private helper Javadoc is short: one-line summary plus `@param` / `@return` / `@throws`. Do not paste the public contract prose.
- Test doubles (`Mockito.mock(OrderService.class)`) target the interface.

`OrderService.java` — interface (Javadoc here):

```java
package com.example.order;

public interface OrderService {

    /**
     * Place a new order for the given user.
     *
     * @param req validated order request; must reference an existing user
     * @return the persisted order projected to the response shape
     * @throws NotFoundException if the user in {@code req} does not exist
     */
    OrderResponse placeOrder(OrderRequest req);
}
```

`OrderServiceImpl.java` — impl (no Javadoc on the public method; private helpers get Javadoc):

```java
package com.example.order;

@Service
@RequiredArgsConstructor
class OrderServiceImpl implements OrderService {

    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;

    @Override
    public OrderResponse placeOrder(OrderRequest req) {
        User user = loadUser(req.userId());
        Order saved = persistOrder(user, req);
        notificationService.notifyOrderPlaced(saved);
        return OrderMapper.toResponse(saved);
    }

    /**
     * Load the user that owns the order, or fail fast if missing.
     *
     * @param userId user id from the validated request
     * @return the managed {@link User} entity
     * @throws NotFoundException if no user matches {@code userId}
     */
    private User loadUser(UUID userId) {
        return userRepository.findById(userId)
            .orElseThrow(() -> new NotFoundException("user"));
    }

    /**
     * Build and persist the {@link Order} entity from the request.
     *
     * @param user owning user, already loaded
     * @param req  validated order request
     * @return the persisted order with id and audit fields populated
     */
    private Order persistOrder(User user, OrderRequest req) {
        Order order = new Order();
        order.setUser(user);
        order.setAmount(req.amount());
        return orderRepository.save(order);
    }
}
```

### 2. Always return through `ResultBuilder`

The codebase has a single response envelope — `Result<T>` — produced by `ResultBuilder`. It carries `success`, `httpStatus`, `data`, `errors`, `pagination`, and an ISO-formatted `time`. Bypassing it fragments the FE error contract (`IGenericErrorResponse`) and breaks the BE↔FE protocol.

- Services return `Result<T>` built via `ResultBuilder.*` static factories — never a raw entity, raw `ResponseEntity`, or a hand-built `new Result<>(...)`.
- Controllers return `ResponseEntity<Result<T>>` by calling `service.x(...).toResponseEntity()` on the service's `Result<T>`.
- Validation failures flow through the same envelope — return `ResultBuilder.badRequest(dataError)` (or the right 4xx factory) from the service. Do not throw from a service for an expected validation failure; reserve exceptions for unrecoverable invariants and let `GlobalExceptionHandler` wrap them.
- Successful list / page responses use `ResultBuilder.fromPage(page)` so pagination metadata is populated automatically.
- No `ResponseEntity.ok(...)` / `ResponseEntity.status(...).body(...)` in controllers — the envelope (`success`, `time`, `errors[]`) is mandatory.
- `Result<T>.toResponseEntity()` already maps `httpStatus` onto the HTTP response — controllers never set status manually.
- `@Valid` + `@Validated` continue to work — `MethodArgumentNotValidException` is converted to a `Result` envelope by `GlobalExceptionHandler`. Use bean-validation annotations for shape checks; use `ResultBuilder.badRequest(...)` for cross-field / business-rule validation.
- For chained service calls where a downstream service returns a failed `Result<X>`, propagate it with `ResultBuilder.withErrors(downstream)` — do not unwrap and re-wrap manually.
- Tests assert on `result.isSuccess()`, `result.getHttpStatus()`, `result.getData()`, `result.getErrors()` — never on a raw `ResponseEntity`'s body type.

Factory cheat-sheet:

| Need | Call |
|------|------|
| 200 with body | `ResultBuilder.success(dto)` |
| 200 no body | `ResultBuilder.success()` |
| 201 with body | `ResultBuilder.created(dto)` |
| 200 paged | `ResultBuilder.fromPage(page)` |
| 400 validation | `ResultBuilder.badRequest(dataError)` |
| 401 / 403 / 404 | `ResultBuilder.unauthorized(...)` / `forbidden(...)` / `notFound(...)` |
| 500 | `ResultBuilder.internalError(...)` |
| Re-wrap a downstream `Result` failure | `ResultBuilder.withErrors(other)` |

Wrong — raw entity from service, raw `ResponseEntity` from controller:

```java
// service
public Order placeOrder(OrderRequest req) {
    return orderRepository.save(...);
}

// controller
@PostMapping
public ResponseEntity<Order> place(@RequestBody OrderRequest req) {
    return ResponseEntity.ok(orderService.placeOrder(req));
}
```

Wrong — service throws on validation:

```java
public Order placeOrder(OrderRequest req) {
    if (req.amount().signum() <= 0) {
        throw new IllegalArgumentException("amount must be positive");
    }
    ...
}
```

Right — service returns `Result<T>`, validation flows through the envelope:

```java
// OrderService.java
public interface OrderService {

    /**
     * Place a new order for the given user.
     *
     * @param userId owning user id
     * @param req    validated order request
     * @return {@link Result} with the persisted order on success, or 400/404 on validation/lookup failure
     */
    Result<OrderResponse> placeOrder(UUID userId, OrderRequest req);
}

// OrderServiceImpl.java
@Override
public Result<OrderResponse> placeOrder(UUID userId, OrderRequest req) {
    if (req.amount().signum() <= 0) {
        return ResultBuilder.badRequest(
            new DataError("amount", "must be positive"));
    }
    Optional<User> user = userRepository.findById(userId);
    if (user.isEmpty()) {
        return ResultBuilder.notFound(new DataError("user", "not found"));
    }
    Order saved = persistOrder(user.get(), req);
    notificationService.notifyOrderPlaced(saved);
    return ResultBuilder.created(OrderMapper.toResponse(saved));
}
```

Right — controller is a one-liner:

```java
@PostMapping
public ResponseEntity<Result<OrderResponse>> place(
        @AuthenticationPrincipal UUID userId,
        @Valid @RequestBody OrderRequest req
) {
    return orderService.placeOrder(userId, req).toResponseEntity();
}
```

Right — paged list:

```java
@Override
public Result<List<OrderResponse>> listOrders(UUID userId, Pageable pageable) {
    Page<OrderResponse> page = orderRepository.findByUserId(userId, pageable)
        .map(OrderMapper::toResponse);
    return ResultBuilder.fromPage(page);
}
```

### 3. Use Lombok `@RequiredArgsConstructor` for DI

Spring beans take their collaborators through constructor injection. Don't hand-write the constructor — let Lombok generate it from `final` fields. This removes boilerplate that drifts out of sync the moment a field is added or renamed.

- For any class with dependencies injected by the Spring container (`@Service`, `@Component`, `@Repository`, `@RestController`, `@Configuration`):
  - Declare each dependency as a `private final` field.
  - Annotate the class with `@RequiredArgsConstructor`.
  - Do not write the constructor manually. Do not annotate with `@Autowired` on the field or on a manual constructor.
- Use `@RequiredArgsConstructor` (not `@AllArgsConstructor`) so only `final` (and `@NonNull`) fields participate — non-injected fields stay out.
- Use `@NoArgsConstructor` alongside it only when JPA / Jackson genuinely requires it (entities, certain DTOs).
- For non-Spring helper classes, the same rule applies: prefer `@RequiredArgsConstructor` over a hand-written constructor when every field is `final`.
- `@Autowired` on a single-constructor class is redundant since Spring 4.3. Drop it.
- `private final` is required — `@RequiredArgsConstructor` only generates parameters for `final` (and `@NonNull`) fields.
- Field injection (`@Autowired private X x;`) is forbidden — it breaks immutability, hides dependencies, and can't be unit-tested without reflection.
- For optional dependencies use `Optional<T>` or `ObjectProvider<T>` as a `final` field — still constructor-injected. Do not reach for `@Autowired(required = false)` on a field.
- Lombok 1.18.x is already on the build; no new dep required. Make sure IntelliJ has the Lombok plugin enabled so generated constructors are visible to navigation.

Wrong — manual constructor + field `@Autowired`:

```java
@Service
public class OrderServiceImpl implements OrderService {

    @Autowired
    private UserRepository userRepository;

    private OrderRepository orderRepository;
    private NotificationService notificationService;

    @Autowired
    public OrderServiceImpl(
            OrderRepository orderRepository,
            NotificationService notificationService
    ) {
        this.orderRepository = orderRepository;
        this.notificationService = notificationService;
    }
    ...
}
```

Right — final fields + `@RequiredArgsConstructor`:

```java
@Service
@RequiredArgsConstructor
class OrderServiceImpl implements OrderService {

    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;
    ...
}
```

Right — entity needing a no-args ctor for JPA, plus a Lombok all-args for code paths:

```java
@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Order {
    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne
    private User user;

    private BigDecimal amount;
}
```

Right — controller:

```java
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    ...
}
```

### 4. Proper Swagger / OpenAPI docs are mandatory

The repo uses `springdoc-openapi` 2.5.0 (`org.springdoc:springdoc-openapi-starter-webmvc-ui`). The live spec is served at `GET /api/v1/api-docs` and the Swagger UI at `/api/v1/swagger-ui`. The FE consumes this spec; missing or wrong docs become wrong client behaviour.

Every public REST endpoint declares all of the following:

- `@Tag` at the controller class level — group + short description.
- `@Operation` on the method — `summary` (short) and `description` (longer; what it does, side effects, auth needs).
- `@ApiResponses` with every status the endpoint can return — at minimum the success status and the realistic 4xx (400 / 401 / 403 / 404 / 409). Generic 500 lives on `GlobalExceptionHandler`.
- `@Parameter` on every path / query / header parameter — `description`, `example`, `required`. `@PathVariable` and `@RequestParam` annotations stay; the swagger annotation sits beside them.
- `@Schema` on every DTO field — `description`, `example`, `requiredMode`, `accessMode` (`READ_ONLY` for response-only fields). DTOs that are exclusively requests or responses are marked with `@Schema(name = "OrderRequest", description = "...")` at the type level.
- Security: protected endpoints declare `@SecurityRequirement(name = "bearerAuth")`. Public endpoints (in `WHITE_LIST_URL`) declare `@SecurityRequirements({})` so the spec doesn't claim auth is required.

If an endpoint takes a request body, the body's DTO must have field-level `@Schema` annotations — Swagger UI's "Try it out" example is generated from those, and an empty example confuses FE integrators.

Additional rules:

- `@AuthenticationPrincipal` parameters use `@Parameter(hidden = true)` — they are populated by Spring, not the client, and must not appear in the spec.
- Do not hand-write OpenAPI YAML. The spec is generated from annotations; YAML drift is what FE bug reports always trace back to.
- Pre-PR pre-flight: boot the app, hit `GET /api/v1/api-docs`, scan the diff for the new endpoint. If a field is missing `description`/`example`, fix the annotation, not the spec.
- Reviewer Check 4 (framework standards) blocks PRs where a new endpoint has no `@Operation` / `@ApiResponses` or a new DTO field has no `@Schema`.
- For deprecations, use `@Operation(deprecated = true)` and `@Schema(deprecated = true)` so the FE sees the field/endpoint as deprecated in Swagger UI before removal.

Wrong — bare controller, no docs:

```java
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    public ResponseEntity<Result<OrderResponse>> place(
            @AuthenticationPrincipal UUID userId,
            @Valid @RequestBody OrderRequest req
    ) {
        return orderService.placeOrder(userId, req).toResponseEntity();
    }
}
```

Right — full docs:

```java
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Place, list, and cancel customer orders.")
@SecurityRequirement(name = "bearerAuth")
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    @Operation(
        summary = "Place a new order",
        description = """
            Creates a new order for the authenticated user. Triggers a notification \
            on success. Returns 400 if the amount is non-positive, 404 if the user \
            no longer exists.
            """
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "201",
            description = "Order placed",
            content = @Content(schema = @Schema(implementation = OrderResponse.class))
        ),
        @ApiResponse(responseCode = "400", description = "Validation failed"),
        @ApiResponse(responseCode = "401", description = "Missing or invalid bearer token"),
        @ApiResponse(responseCode = "404", description = "User not found")
    })
    public ResponseEntity<Result<OrderResponse>> place(
            @Parameter(hidden = true) @AuthenticationPrincipal UUID userId,
            @Valid @RequestBody OrderRequest req
    ) {
        return orderService.placeOrder(userId, req).toResponseEntity();
    }
}
```

DTO with field-level `@Schema`:

```java
@Schema(name = "OrderRequest", description = "Payload for placing a new order.")
public record OrderRequest(
    @Schema(
        description = "Order amount in the user's currency.",
        example = "49.99",
        requiredMode = Schema.RequiredMode.REQUIRED
    )
    @NotNull
    @Positive
    BigDecimal amount,

    @Schema(
        description = "ISO-4217 currency code.",
        example = "NPR",
        requiredMode = Schema.RequiredMode.REQUIRED
    )
    @NotBlank
    String currency,

    @Schema(
        description = "Optional buyer note shown to the seller.",
        example = "Please ship before Friday.",
        requiredMode = Schema.RequiredMode.NOT_REQUIRED
    )
    String note
) {}
```

Path / query parameter docs:

```java
@GetMapping("/{orderId}")
@Operation(summary = "Fetch a single order by id")
@ApiResponses({
    @ApiResponse(responseCode = "200", description = "Order found"),
    @ApiResponse(responseCode = "404", description = "Order not found")
})
public ResponseEntity<Result<OrderResponse>> get(
        @Parameter(description = "Order id", example = "9f1c…", required = true)
        @PathVariable UUID orderId
) {
    return orderService.getOrder(orderId).toResponseEntity();
}
```

Public endpoint — no auth:

```java
@PostMapping("/login")
@Operation(summary = "Exchange credentials for a JWT")
@SecurityRequirements({})   // overrides class-level bearer requirement
public ResponseEntity<Result<LoginResponse>> login(
        @Valid @RequestBody LoginRequest req
) {
    return authenticationService.login(req).toResponseEntity();
}
```

### 5. Errors: domain enum + `DataError` + i18n bundle (no literal strings)

Every error returned from a service is built from a **domain error enum** through `DataErrorBuilder.localized(...)`, with the human-readable text resolved at build time from the i18n resource bundle. Literal English error strings inside service code, controllers, or exceptions are not allowed. This is the only way a `DataError` reaches `Result.failure(...)` or the `GlobalExceptionHandler`.

Why: error text is not part of the service contract. It is locale-, brand-, and copy-team-owned. Hard-coded strings drift between services, leak partial English into the FE, and force code changes to fix typos. The enum is the contract; the bundle is the copy.

**Anatomy — five pieces, all required:**

1. **A domain error enum.** One enum per bounded module (auth, transaction, payment-mode, …). Values are `SCREAMING_SNAKE_CASE`. The enum lives near the module it serves: `com.example.api.<module>.constants.<Module>Errors` (or `.enums` if the module already uses that package). When a module has multiple error families, group them as nested enums inside a single `interface <Module>DataErrors` (see `com.example.api.paymentmode.constants.PaymentModeDataErrors` for the canonical example with `PaymentModeErrors`, `ClientPaymentModeErrors`, `PaymentStructureErrors`).
2. **A resource-bundle entry per enum value.** Key format is `<EnumSimpleClassName>.<ENUM_VALUE>=<message text>` and lives in `src/main/resources/i18n/error-messages.properties` (and locale variants `error-messages_en.properties`, `error-messages_en_US.properties`, etc.). Placeholders use `MessageFormat` syntax — `{0}`, `{1}`, `{2}` — and apostrophes are doubled (`''`) because MessageFormat treats a single apostrophe as an escape. The key naming is not optional: `DataErrorBuilder.localized(...)` derives it as `enum.getClass().getSimpleName() + "." + enum.name()`.
3. **A `DataError` factory in the module's builder catalog.** The catalog is a class (or interface, for static-only contents) named `<Module>DataErrors` / `<Module>ErrorBuilder` / `<Module>Errors`. It exposes:
   - `public static final DataErrorBuilder XXX_ERROR = DataErrorBuilder.localized(<Enum.VALUE>).statusCode(...).fromErrorBundle();` for the no-params case (one allocation, reusable template).
   - `public static DataError xxxError(String paramA, String paramB) { return DataErrorBuilder.localized(...).statusCode(...).params(paramA, paramB).fromErrorBundle().build(); }` for the parameterized case.
   - Construction always ends in `.fromErrorBundle().build()` (or `.fromMessageBundle()` only for user-facing notification copy that lives in `messages.properties` rather than `error-messages.properties`).
4. **The shared `DataError` and `DataErrorBuilder`** at `com.example.api.<package>.query.DataError` / `DataErrorBuilder`. Do not create per-module copies of these — every service already has them.
5. **`MessageSource` wired in `AppConfig`.** A `ReloadableResourceBundleMessageSource` with basenames `classpath:i18n/messages`, `classpath:i18n/error-messages`, `classpath:i18n/validation-messages`, `UTF-8` encoding, `setCacheSeconds(3600)`. The validator (`LocalValidatorFactoryBean`) calls `setValidationMessageSource(messageSource())` so `@Constraint` messages also localize. New services must mirror this exact config — drift here causes silent fallback to `???key???` rendering in production.

**Service call shape (canonical):**

```java
@Service
@RequiredArgsConstructor
public class ClientFeesServiceImpl implements ClientFeesService {

    private final ClientFeesRepository repository;

    @Override
    public Result<ClientFee> findById(String id) {
        return repository.findById(id)
            .map(ResultBuilder::ok)
            .orElseGet(() -> ResultBuilder.failure(
                ClientFeesDataErrors.feeNotFound(id)   // returns DataError, message already resolved
            ));
    }
}
```

Controllers never construct `DataError`s themselves. They call services and forward `Result.toResponseEntity()`. The `GlobalExceptionHandler` reuses the same builders (`CommonErrorBuilder.NOT_FOUND_ERROR.build()`, `localized(CommonErrors.INVALID_PARAMETER_VALUE)...`) for framework-level exceptions so the failure shape is identical whether the error comes from a service or from Spring.

**Required:**

- a new error condition adds **one enum value + one bundle entry + one catalog method** (or `public static final` template for zero-arg errors). No exceptions.
- the enum value name and the bundle key must match exactly (`enum FooErrors { BAR_BAZ }` → `FooErrors.BAR_BAZ=…`). The build will silently render `???FooErrors.BAR_BAZ???` if they drift — there is no compile-time check.
- `statusCode(...)` is set on every builder. Default zero is a sentinel and propagates into the response.
- parameter order in `.params(...)` matches `{0}`, `{1}`, `{2}` in the bundle — verified by a unit test on every parameterized error (build the `DataError`, assert message string contains all expected substitutions).
- per-service bundle files exist in all relevant locales the service is configured to serve. Adding `error-messages.properties` without an `error-messages_en.properties` is fine **only** when `en` is the configured default and the team accepts the bundle is English-only for now; otherwise add the locale variant.
- `error-messages.properties` is the **only** place error copy lives. `messages.properties` is for user-facing notification / template copy (transaction notifications, referral copy, etc.) and is resolved via `.fromMessageBundle()`. Mixing the two costs reviewer time every PR.
- enum errors travel as `errorCode = <ENUM_NAME>` on the wire; FE pattern-matches on `errorCode`, not `message`. Renaming an enum value is a contract break — treat it like a DTO field rename.

**Wrong — literal strings, no enum, no bundle:**

```java
// service
public Result<Transaction> cancel(String id) {
    return Result.failure(
        new DataError("400", "The transaction cancellation is not allowed.")   // hard-coded English
    );
}

// or worse, in an exception:
public TransactionCannotBeCancelledException(String id) {
    super("Transaction " + id + " cannot be cancelled");                       // string concatenation
    this.error = new DataError("400", "Transaction cannot be cancelled");      // duplicates the message
}
```

This bypasses i18n, breaks FE `errorCode` matching (there is no stable code), and forces a deploy to fix a typo.

**Right — enum + catalog method + bundle:**

```java
// 1) enum in the module: com.example.api.transaction.constants.TransactionErrors
public enum TransactionErrors {
    TRANSACTION_NOT_FOUND,
    TRANSACTION_CANCELLATION_NOT_ALLOWED,
    INVALID_TRANSACTION_STATUS
}

// 2) bundle entry in src/main/resources/i18n/error-messages.properties
TransactionErrors.TRANSACTION_NOT_FOUND=Transaction [{0}] is not found.
TransactionErrors.TRANSACTION_CANCELLATION_NOT_ALLOWED=Transaction [{0}] cannot be cancelled in status ''{1}''.
TransactionErrors.INVALID_TRANSACTION_STATUS=Invalid status ''{0}'' for transaction.

// 3) catalog in the module: com.example.api.transaction.constants.TransactionDataErrors
public interface TransactionDataErrors {

    DataErrorBuilder TRANSACTION_NOT_FOUND_BUILDER =
        DataErrorBuilder.localized(TransactionErrors.TRANSACTION_NOT_FOUND)
            .statusCode(HttpStatus.NOT_FOUND.value())
            .fromErrorBundle();

    static DataError transactionNotFound(String id) {
        return DataErrorBuilder.localized(TransactionErrors.TRANSACTION_NOT_FOUND)
            .statusCode(HttpStatus.NOT_FOUND.value())
            .params(id)
            .fromErrorBundle()
            .build();
    }

    static DataError cancellationNotAllowed(String id, TransactionStatus status) {
        return DataErrorBuilder.localized(TransactionErrors.TRANSACTION_CANCELLATION_NOT_ALLOWED)
            .statusCode(HttpStatus.BAD_REQUEST.value())
            .params(id, status.name())
            .fromErrorBundle()
            .build();
    }
}

// 4) service uses it
@Override
public Result<Transaction> cancel(String id) {
    return repository.findById(id)
        .map(txn -> txn.isCancellable()
            ? ResultBuilder.ok(doCancel(txn))
            : ResultBuilder.<Transaction>failure(
                  TransactionDataErrors.cancellationNotAllowed(id, txn.getStatus())))
        .orElseGet(() -> ResultBuilder.failure(
            TransactionDataErrors.transactionNotFound(id)));
}
```

The catalog stays close to the enum (same package) so a reviewer sees enum, bundle key contract, and consumer in one folder. `CommonErrorBuilder` in `com.example.api.common.utils` is the canonical example for cross-module errors (`NOT_FOUND_ERROR`, `INVALID_CLIENT_ID_ERROR`, `userAccountLockedError()`, …). `PaymentModeDataErrors` in `com.example.api.paymentmode.constants` is the canonical example for module-scoped errors with nested enums.

**`GlobalExceptionHandler` integration:** Spring exceptions (`MethodArgumentNotValidException`, `MethodArgumentTypeMismatchException`, `AccessDeniedException`, `NoHandlerFoundException`, `HttpRequestMethodNotSupportedException`, `AuthenticationException`) all map to `DataError`s through the same builder catalog — `CommonErrorBuilder.FORBIDDEN_ERROR.build()`, `CommonErrorBuilder.NOT_FOUND_ERROR.build()`, `localized(CommonErrors.INVALID_PARAMETER_VALUE).params(value, name).fromErrorBundle().build()`. Adding a new exception handler in `GlobalExceptionHandler` follows the same rule: never `new DataError(code, "string literal")`; always go through the enum + bundle path.

**Reviewer Check 5 (framework standards) — blockers:**

- any `new DataError(...)` call site outside `DataErrorBuilder`, `DataError` itself, or a unit test fixture
- any service / controller / exception that builds a `DataError` without going through `DataErrorBuilder.localized(...)`
- a new error enum value added without a matching bundle entry (and matching value count for placeholders)
- a new error enum value added without a catalog entry / factory method
- a builder call missing `.statusCode(...)` or missing `.fromErrorBundle()` / `.fromMessageBundle()`
- error copy added to `messages.properties` (notification bundle) instead of `error-messages.properties`

### 6. Centralize externalized config in `@Validated @ConfigurationProperties`, not scattered `@Value`

Externalized configuration belongs in one typed, validated `@ConfigurationProperties` holder per service — the `GoatProperties` pattern (`@Configuration @ConfigurationProperties(prefix = "goat") @Validated`, with nested `@Getter @Setter` holders). Scattering `@Value("${...}")` across constructors fragments configuration: the same key is defaulted differently in different files, a missing key fails at first use instead of at boot, types are stringly-typed, and there is no single place to validate invariants. A typed holder fixes all four — keys live in one tree, types are real (`Duration`, `int`, enums), defaults live in `application*.properties`, and `@Validated` + bean-validation fires fail-closed at context bind.

- Prefer a nested holder field read through `goatProperties.getX().getY()` over a constructor `@Value("${x.y}")` parameter.
- The holder is `@Validated`; nested holders that carry constraints are cascaded with `@Valid` so the constraints actually fire on bind (an un-cascaded `@NotNull` on a nested type silently never runs — that looks done but ships fail-open).
- Security- or correctness-critical invariants (a secret's min length, two secrets being distinct, a required URL) are bean-validation constraints ON the holder — `@NotBlank`, `@Size(min = …)`, a custom cross-field `@Constraint` for relationships bean validation has no built-in operator for. The service then fails to START on misconfiguration, in the same place the property is defined. Do not push these checks into an imperative `@PostConstruct` on a consumer — that re-scatters validation onto the wrong class.
- **Bind enums and enum collections directly.** A config value with a fixed value set is typed as the enum (or `Set<MyEnum>` / `List<MyEnum>`), not as a `String` parsed at runtime. Spring binds the enum directly and **fails to start on an invalid value** — fail-fast at boot beats a runtime CSV parser that silently drops or mis-maps tokens. Drop hand-rolled `resolveX(String csv)` parsing in favor of the typed binding. (Where a downstream WIRE contract must tolerate unknown tokens, that tolerance lives in the consumer/deserializer, not in the producer's config binding — the producer config stays fail-fast.)
- Keep `@Value` only for the rare genuinely cross-cutting single value that does not belong to any domain holder (and even then, prefer a holder). Never use `@Value` for a group of related keys.
- `@Qualifier("beanName")` on a bean parameter is NOT a `@Value` — bean qualifiers are unaffected by this rule and stay.

Wrong — scattered `@Value` constructor injection + runtime CSV parsing:

```java
@Component
public class ShortLinkRestClient {

    private final RestTemplate restTemplate;
    private final String apiBaseUrl;

    public ShortLinkRestClient(
            @Qualifier("shortLinkRestTemplate") RestTemplate restTemplate,
            @Value("${tracking.short-link.api-base-url}") String apiBaseUrl
    ) {
        this.restTemplate = restTemplate;
        this.apiBaseUrl = apiBaseUrl;
    }
}

@Service
class NotifierImpl {
    private final Set<Channel> channels;
    NotifierImpl(@Value("${notify.channels}") String csv) {
        this.channels = resolveChannels(csv);   // hand-rolled CSV parse, drops bad tokens silently
    }
}
```

Right — typed `@Validated @ConfigurationProperties` holder + direct enum-Set binding:

```java
@Configuration
@ConfigurationProperties(prefix = "goat")
@Validated
@Getter
@Setter
public class GoatProperties {

    @Valid
    private TransactionTracking tracking;

    @Data
    public static class TransactionTracking {
        @Valid
        private TrackingPepper pepper;
        private ShortLink shortLink;
        private Set<NotificationChannel> notificationChannels;   // enum Set — fails fast on bad value
    }

    @Data
    public static class TrackingPepper {
        @NotBlank @Size(min = 32)
        private String code;
        @NotBlank @Size(min = 32)
        private String session;
        // class-level cross-field @Constraint enforces code != session
    }

    @Data
    public static class ShortLink {
        private String apiBaseUrl;
        private String apiPath;
        private int retryAttempts;
    }
}
```

```java
@Component
@RequiredArgsConstructor
public class ShortLinkRestClient {

    @Qualifier("shortLinkRestTemplate")
    private final RestTemplate restTemplate;
    private final GoatProperties goatProperties;

    private String apiBaseUrl() {
        return goatProperties.getTracking().getShortLink().getApiBaseUrl();
    }
}
```

The in-repo `GoatProperties` (transaction-service) is the canonical "Right" example: one prefixed tree, `@Validated`, `@Valid` cascade, typed `Duration`/`int`/enum fields, pepper constraints that fail boot closed, and `notificationChannels` bound as a `Set<NotificationChannel>`.

Authority: standard-tier. **Reviewer Check 4 (framework standards)** blocks PRs that add a group of related `@Value` keys instead of extending the typed holder, that bind a fixed-value-set config as a `String` parsed at runtime instead of as an enum, or that add a nested validated holder without the `@Valid` cascade that makes its constraints fire.

### 7. Filter in the query, not in memory

A repository lookup that immediately discards rows with a `.filter(...)` should express that predicate as a Spring Data derived-query method instead. Fetching a document only to drop it wastes a round trip, and the intent ("find the one that is not yet expired") reads far better as a method name than as a downstream `Optional`/`Stream` filter. Repositories own storage *and* the predicates the store can evaluate; an `if`/`filter` ladder over already-loaded results is business branching that does not belong on the read path.

- `findById(id).filter(x -> !x.isExpired())` → declare `Optional<X> findByIdAndExpiredFalse(String id)` and call that.
- Applies to boolean flags (`…AndExpiredFalse`, `…AndActiveTrue`), status/field equality (`…AndStatus(Status s)`), and existence — anything Spring Data derives from the method name.
- Keep genuinely complex predicates (date math, cross-field, computed) in the service or a `@Query`. The rule is narrow: do not re-fetch-and-drop on a condition the store can evaluate directly.
- A derived finder is persistence (allowed on the repository); an `if` ladder over results is workflow policy (not allowed on the repository — see "Repositories should stay persistence-focused").

Wrong — fetch then drop in memory:

```java
repository.findById(trackingCodeId)
    .filter(trackingCode -> !trackingCode.isExpired())
    .ifPresentOrElse(tc -> flip(repository, tc), () -> log.debug("no-op"));
```

Right — push the guard into a derived query:

```java
// repository
Optional<TrackingCode> findByIdAndExpiredFalse(String id);

// caller
repository.findByIdAndExpiredFalse(trackingCodeId)
    .ifPresentOrElse(tc -> flip(repository, tc), () -> log.debug("no-op"));
```

Authority: standard-tier. **Reviewer Check 4 (framework standards)** flags a `repository.findX(...).filter(...)` that drops rows on a store-evaluable condition.

### 8. Shared HTTP clients are beans — inject them, do not `new` them in the consumer

A `RestTemplate` / `WebClient` / SDK client that carries bounded timeouts or shared configuration is a `@Bean`, built once in a `@Configuration`, and injected into the consumer (`@Qualifier("…")` when several of the same type exist). A consumer that constructs its own client inside its constructor cannot be handed a `MockRestServiceServer`-bound template (or a mock) in tests, duplicates timeout/config wiring in a leaf class, and hides a shared transport concern where no one looks for it.

- Define the client as a `@Bean` in a `@Configuration`; pull its tunables (timeouts, base config) from the typed config holder (§6), never from `@Value` or inline literals.
- Inject it as a `final` field and let `@RequiredArgsConstructor` (§3) wire it; disambiguate with `@Qualifier` on the field/parameter when more than one bean of that type exists.
- The consumer keeps only request-shaping and guard logic (e.g. an SSRF host check on the configured base URL) — not transport construction.
- Put HTTP-client beans (`RestTemplate` / `WebClient` / SDK clients) in a dedicated transport `@Configuration` — `RestTemplateConfig` or a feature-specific `*RestClientConfig` — **not** in a catch-all `AppConfig`. `AppConfig` is for security/serialization/locale wiring; transport beans scattered there hide a shared concern where no one looks for it. A `sparrowRestTemplate` belongs in `RestTemplateConfig`, not `AppConfig`.

Wrong — client built inside the consumer (untestable, config inlined):

```java
@Component
public class ShortLinkRestClient {

    private final RestTemplate restTemplate;

    public ShortLinkRestClient(@Value("${tracking.short-link.timeout}") Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) timeout.toMillis());
        factory.setReadTimeout((int) timeout.toMillis());
        this.restTemplate = new RestTemplate(factory);   // can't be mocked in a test
    }
}
```

Right — bean in a config, injected by qualifier, timeout from the holder:

```java
@Configuration
class ShortLinkRestClientConfig {

    @Bean
    RestTemplate shortLinkRestTemplate(GoatProperties goatProperties) {
        Duration timeout = goatProperties.getTracking().getShortLink().getTimeout();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) timeout.toMillis());
        factory.setReadTimeout((int) timeout.toMillis());
        return new RestTemplate(factory);
    }
}

@Component
@RequiredArgsConstructor
public class ShortLinkRestClient {

    @Qualifier("shortLinkRestTemplate")
    private final RestTemplate shortLinkRestTemplate;
    private final GoatProperties goatProperties;
}
```

Authority: standard-tier. **Reviewer Check 4 (framework standards)** flags a bean that `new`s its own shared HTTP client instead of injecting a configured one.

<<<END>>>

<<<FILE .claude/standards/frameworks/nestjs.md>>>
# NestJS

Status: company-customizable standard

Used in:

- `connector-service`

This standard is for the NestJS integration service in this repo. It should be refined with team-specific conventions while keeping the current module-oriented architecture clear and safe for external-provider work.

## Module or Component Structure

- Organize code by domain module, not by generic file type across the whole project.
- A typical module should keep together:
  - controller
  - service
  - DTOs
  - schemas
  - repository or persistence abstraction
  - ports or provider interfaces where useful
- Shared infrastructure such as config, Kafka, auth helpers, and queue setup can live in dedicated cross-cutting modules.
- Provider-specific logic should stay inside the owning domain module unless it becomes a true platform concern.
- Queue processors should stay close to the domain they mutate.

## State Management Guidance

- Persisted integration state should be the source of truth for long-running provider workflows.
- Queue retry state, partner transaction state, and reconciliation state should be explicit in repositories and status helpers rather than inferred from logs.
- If a service method schedules follow-up work, the persistence update and queue intent should be easy to trace together.
- Keep status mapping in one well-owned place per provider whenever possible.

## Routing Guidance

- Controllers should expose only the API surface owned by the module.
- Admin, internal, and provider-facing routes should be separated clearly when their consumers differ.
- Webhook or callback endpoints should be isolated from normal client-facing transaction routes.
- Routes should reflect domain ownership, not temporary implementation convenience.

## Validation Patterns

- Use DTO classes and validation decorators for controller input.
- Validate queue payloads and Kafka messages at the module boundary, even if they come from internal producers.
- Keep provider response normalization and validation explicit before persistence updates.
- When provider inputs are partial or inconsistent, validate before mutating local state.
- Do not rely on external partner correctness as a replacement for local validation.

## API Boundary Rules

- Controllers and message handlers are adapters. Services own the behavior.
- Repositories and schema layers should not expose transport-specific shapes if a domain DTO is more stable.
- SOAP, REST, Kafka, and queue integration code should be wrapped behind service or port layers so domain logic is not tightly coupled to a transport implementation.
- Config values should be accessed through the local config layer rather than scattered environment reads.
- External-provider and internal-client contracts should remain distinct unless the overlap is intentional and documented.

## Testing Patterns

- Add unit tests for:
  - DTO validation
  - provider response transformation
  - repository update behavior
  - service retry and scheduling decisions
- Add processor tests for delayed jobs, retries, and duplicate work handling.
- Add controller tests for critical route behavior and error mapping.
- E2E coverage is expected when module wiring, auth, or queue integration meaningfully affects correctness.
- Payment and refund flows need failure-path coverage, not just success-path assertions.

## Anti-Patterns to Avoid

- Controller methods that directly perform provider transport work
- Queue processors that embed large amounts of business logic with no service abstraction
- Reusing raw provider DTOs as local domain models
- Direct environment access throughout the codebase instead of a config service
- Module boundaries that become meaningless because shared folders absorb all new behavior
- Unbounded retries or duplicate queue scheduling without explicit safeguards

<<<END>>>

<<<FILE .claude/standards/frameworks/nextjs.md>>>
# Next.js

Status: company-customizable standard

Used in:

- `web-app`

This standard is for the customer-facing Next.js app in this repo. It should be refined around the team’s preferred app-router practices, but it should keep server and client responsibilities explicit.

## Module or Component Structure

- Use route and feature boundaries as the first organizing principle.
- App-router files should stay thin and compose feature modules, shared layout pieces, and boundary helpers.
- Keep transport concerns, analytics, store logic, and UI composition in separate modules once they become non-trivial.
- Shared UI belongs in reusable component areas only when the abstraction is stable across flows.
- Browser-only vendor integrations should stay in clearly client-side modules.

## State Management Guidance

- Use local component state for local interaction.
- Use the existing shared-store patterns only for cross-route or broadly shared client state.
- Keep server-derived data and client-only UI state conceptually separate even when both appear in one screen.
- Do not mirror API data into multiple client stores unless there is a strong reason.

## Routing Guidance

- Follow app-router conventions consistently.
- Route groups, nested layouts, and page boundaries should reflect product structure, not incidental file convenience.
- Guard logic, redirect behavior, and auth-aware navigation should be centralized at route or middleware boundaries where possible.
- Do not spread route protection logic across many leaf components.
- Client components should be marked intentionally, not by default.

## Validation Patterns

- Validate user input before submission using the app’s chosen validation approach.
- Re-validate transformed payloads before crossing app-specific API boundaries if the transformation can change semantics.
- Environment-dependent values and analytics payloads should be normalized before use.
- Query params, route params, and browser-storage derived values should be treated as untrusted input.

## API Boundary Rules

- Keep API calls in dedicated client or service layers.
- Distinguish clearly between:
  - server-side data work
  - client-side fetches
  - proxy or middleware behavior
  - analytics vendor calls
- Browser-only SDKs must not leak into server-side modules.
- Auth, token refresh, and request decoration should be centralized rather than recreated per feature.
- When backend contracts are awkward, adapt them once in a boundary layer rather than spreading contract quirks through UI code.

## Testing Patterns

- Route-level behavior should be tested where redirects, auth gating, or shared layout behavior matter.
- Feature tests should cover:
  - forms
  - API state transitions
  - important store interactions
  - client-only vendor initialization paths
- Boundary helpers such as auth utilities, route guards, and analytics managers deserve focused tests because they affect many screens.
- Prefer tests that confirm user-visible behavior and data flow over tests that assert on internal component trivia.

## Anti-Patterns to Avoid

- Marking large areas as client components without a clear need
- Duplicating auth and fetch behavior across many route files
- Calling browser SDKs from mixed or server-adjacent modules
- Parsing route params or query params ad hoc in many places
- Route files growing into full feature implementations with no supporting modules
- Treating app-router structure as a place to hide business logic

<<<END>>>

<<<FILE .claude/standards/frameworks/react.md>>>
# React

Status: company-customizable standard

Used in:

- `admin-app`
- `web-app`

This standard covers React usage across the frontend apps in this repo. It should be customized per app where necessary, but the team should try to preserve consistent component and state patterns across both codebases.

## Module or Component Structure

- Organize by feature or route area first, then by reusable component layer.
- Keep presentational UI, form logic, API calls, analytics hooks, and state orchestration in separate files once a component becomes non-trivial.
- Shared components should be extracted only when they are stable and truly reused.
- Page-level or route-level components should compose feature modules rather than owning all business logic inline.
- Validation, transformation, and vendor adapter code should not live directly inside large JSX files unless the behavior is tiny and local.

## State Management Guidance

- Prefer the state tool already established by the owning app:
  - existing stores in `web-app`
  - Redux Toolkit in `admin-app`
- Keep state close to its owner. Local component state is preferred for purely local UI concerns.
- Promote state to shared stores only when it is cross-route, cross-feature, or needed for coordinated async flows.
- Avoid duplicated sources of truth between store state, server state, and derived UI state.
- Derived values should usually be computed from existing state rather than stored redundantly unless performance or consistency requires it.

## Routing Guidance

- Route ownership should match feature ownership.
- Route components should handle composition, guards, and high-level loading states, then hand off to domain components.
- Avoid burying navigation rules inside random child components when the route or feature boundary is the real owner.
- Shared navigation helpers are acceptable when route rules are repeated and stable.
- Admin and customer experiences should keep clearly separate route mental models, even if they share some UI primitives.

## Validation Patterns

- Form validation should be explicit and centralized in the established validation layer for the app.
- Validate again at the API boundary for transformed payloads when business rules can drift from the raw form rules.
- Keep validation messages and field mapping close enough to the form to stay maintainable, but move reusable validation logic into shared modules when repeated.
- Vendor SDK inputs, analytics events, and client-side persistence payloads should be validated or normalized before use.

## API Boundary Rules

- API clients should be the boundary for HTTP transport details.
- Components should consume typed request and response helpers rather than building raw fetch or axios payloads inline across the app.
- Keep serialization, auth-header handling, retry behavior, and error mapping inside shared client layers when possible.
- UI components should not depend directly on backend DTO quirks if a local adapter can isolate that shape.
- Analytics and other browser vendors are also API boundaries and should be accessed through shared managers, not scattered direct SDK calls.

## Testing Patterns

- Test route or feature behavior, not only small rendering snapshots.
- Add tests for:
  - validation behavior
  - important async states
  - guard or redirect logic
  - state updates after successful and failed API calls
- Shared state selectors and transformation helpers should have focused tests when they encode business logic.
- Analytics or vendor wrappers should be tested where they transform or filter meaningful data.
- Prefer tests that explain user behavior and domain consequences over tests that merely mirror implementation details.

## Anti-Patterns to Avoid

- Huge route components that combine fetch logic, validation, analytics, and rendering in one file
- Multiple competing state layers for the same data without a clear source of truth
- Direct API calls repeated across components instead of shared boundary code
- Form validation duplicated inconsistently across similar screens
- Business logic hidden inside JSX branches or inline callbacks
- Premature extraction of generic components that erase domain clarity

<<<END>>>

<<<FILE .claude/standards/frameworks/flutter.md>>>
# Flutter

Status: company-customizable standard

Used in:

- `mobile-app`
- `mobile-app/packages/design_system`

This standard is for the Flutter applications and shared design-system package in this repo. It should be tuned by the team, but it should preserve clear feature boundaries and keep platform integrations behind stable wrappers.

## Module or Component Structure

- Organize code by feature first, then by state, models, and widgets within that feature.
- Keep shared design-system components in the design-system package or shared UI layers, not copied between features.
- App bootstrap, environment wiring, and service registration should remain in the established startup and DI layers.
- Platform-specific integrations should live behind utility, manager, or service wrappers rather than inside widgets.
- Large screens should compose smaller widgets with clear ownership of layout, state, and side effects.

## State Management Guidance

- Follow the established bloc or cubit patterns already used by the app.
- Feature state should be owned by the feature unless a wider cross-app concern truly exists.
- Do not create multiple competing state-management styles inside one feature.
- Keep long-lived app state, transient UI state, and server-derived state conceptually separate.
- State transitions for auth, onboarding, payments, or analytics identity should be modeled explicitly rather than hidden in widget callbacks.

## Routing Guidance

- Navigation structure should reflect feature ownership and user journey, not only widget hierarchy.
- Centralize route definitions and navigation helpers where that improves consistency.
- Auth and onboarding gates should be handled at clear navigation boundaries.
- Avoid embedding deep navigation decision trees inside leaf widgets when a higher-level flow object or coordinator is the real owner.

## Validation Patterns

- Validate user input before API submission and again where transformed data crosses a boundary into network, storage, or SDK calls.
- Model validation rules close to the owning feature, with shared validators extracted only when genuinely reused.
- Environment-derived configuration, platform callbacks, and deep-link or route payloads should be treated as untrusted input.
- Device and SDK integration data should be normalized before it reaches feature state.

## API Boundary Rules

- Network access should go through the app’s client and service layers instead of ad hoc calls from widgets.
- Vendor SDKs such as analytics, auth, and payment SDKs should be wrapped behind local abstractions.
- Widgets should consume domain-friendly models rather than raw transport payloads whenever possible.
- Secure storage, local persistence, and remote APIs are all boundaries and should have clear owners.
- Feature code should not know more than necessary about environment wiring, headers, or vendor-specific setup.

## Testing Patterns

- Add bloc or cubit tests for meaningful state transitions.
- Add widget tests for critical user flows and UI branching.
- Add focused tests for service wrappers when they transform or filter integration payloads.
- Shared design-system components should be tested when behavior or theming logic is important.
- Startup, auth, and payment-sensitive flows should have smoke or integration-style coverage when initialization order matters.

## Anti-Patterns to Avoid

- Business logic inside large widget trees or `build` methods
- Direct SDK usage spread through feature widgets
- Multiple state layers representing the same source of truth
- Navigation decisions buried in low-level components
- Hand-editing generated model code
- Shared component extraction that erases domain-specific clarity

<<<END>>>

<<<FILE .claude/skills/gitnexus/gitnexus-guide/SKILL.md>>>
---
name: gitnexus-guide
description: "Use when the user asks about GitNexus itself — available tools, how to query the knowledge graph, MCP resources, graph schema, or workflow reference. Examples: \"What GitNexus tools are available?\", \"How do I use GitNexus?\""
---

# GitNexus Guide

Quick reference for all GitNexus MCP tools, resources, and the knowledge graph schema.

## Always Start Here

For any task involving code understanding, debugging, impact analysis, or refactoring:

1. **Read `gitnexus://repo/{name}/context`** — codebase overview + check index freshness
2. **Match your task to a skill below** and **read that skill file**
3. **Follow the skill's workflow and checklist**

> If step 1 warns the index is stale, run `node .gitnexus/run.cjs analyze` in the terminal first.

## Skills

| Task                                         | Skill to read       |
| -------------------------------------------- | ------------------- |
| Understand architecture / "How does X work?" | `gitnexus-exploring`         |
| Blast radius / "What breaks if I change X?"  | `gitnexus-impact-analysis`   |
| Trace bugs / "Why is X failing?"             | `gitnexus-debugging`         |
| Rename / extract / split / refactor          | `gitnexus-refactoring`       |
| Tools, resources, schema reference           | `gitnexus-guide` (this file) |
| Index, status, clean, wiki CLI commands      | `gitnexus-cli`               |

## Tools Reference

| Tool             | What it gives you                                                        |
| ---------------- | ------------------------------------------------------------------------ |
| `query`          | Process-grouped code intelligence — execution flows related to a concept |
| `context`        | 360-degree symbol view — categorized refs, processes it participates in  |
| `impact`         | Symbol blast radius — what breaks at depth 1/2/3 with confidence         |
| `detect_changes` | Git-diff impact — what do your current changes affect                    |
| `rename`         | Multi-file coordinated rename with confidence-tagged edits               |
| `cypher`         | Raw graph queries (read `gitnexus://repo/{name}/schema` first)           |
| `list_repos`     | Discover indexed repos (paginated — `limit`/`offset`)                    |

### Paginating `list_repos`

`list_repos` is paginated so a large registry is not truncated by MCP/LLM token limits. It takes optional `limit` (default **50**, max **200**) and `offset`, and returns:

```jsonc
{
  "repositories": [
    { "name": "...", "path": "...", "indexedAt": "...", "lastCommit": "...", "stats": { } }
  ],
  "pagination": {
    "total": 437,
    "limit": 50,
    "offset": 0,
    "returned": 50,
    "hasMore": true,
    "nextOffset": 50
  }
}
```

To enumerate **every** repository, keep calling with `offset` set to `pagination.nextOffset` until `hasMore` is `false`:

```text
list_repos {}               → repos 1–50,    nextOffset 50,  hasMore true
list_repos { offset: 50 }   → repos 51–100,  nextOffset 100, hasMore true
…
list_repos { offset: 400 }  → repos 401–437,                 hasMore false   (done)
```

Notes: `offset` ≥ `total` returns an empty page (with `total` still reported). Out-of-range or malformed `limit`/`offset` (non-integer, `limit` outside `[1, 200]`, `offset < 0`) are rejected with a clear error — `limit` above the max is rejected, not silently capped. The order is deterministic (lower-cased name, then path), so paging never skips or duplicates an entry while the registry is unchanged.

## Resources Reference

Lightweight reads (~100-500 tokens) for navigation:

| Resource                                       | Content                                   |
| ---------------------------------------------- | ----------------------------------------- |
| `gitnexus://repo/{name}/context`               | Stats, staleness check                    |
| `gitnexus://repo/{name}/clusters`              | All functional areas with cohesion scores |
| `gitnexus://repo/{name}/cluster/{clusterName}` | Area members                              |
| `gitnexus://repo/{name}/processes`             | All execution flows                       |
| `gitnexus://repo/{name}/process/{processName}` | Step-by-step trace                        |
| `gitnexus://repo/{name}/schema`                | Graph schema for Cypher                   |

## Graph Schema

**Nodes:** File, Function, Class, Interface, Method, Community, Process
**Edges (via CodeRelation.type):** CALLS, IMPORTS, EXTENDS, IMPLEMENTS, DEFINES, MEMBER_OF, STEP_IN_PROCESS

```cypher
MATCH (caller)-[:CodeRelation {type: 'CALLS'}]->(f:Function {name: "myFunc"})
RETURN caller.name, caller.filePath
```

<<<END>>>

<<<FILE .claude/skills/gitnexus/gitnexus-exploring/SKILL.md>>>
---
name: gitnexus-exploring
description: "Use when the user asks how code works, wants to understand architecture, trace execution flows, or explore unfamiliar parts of the codebase. Examples: \"How does X work?\", \"What calls this function?\", \"Show me the auth flow\""
---

# Exploring Codebases with GitNexus

## When to Use

- "How does authentication work?"
- "What's the project structure?"
- "Show me the main components"
- "Where is the database logic?"
- Understanding code you haven't seen before

## Workflow

```
1. READ gitnexus://repos                          → Discover indexed repos
2. READ gitnexus://repo/{name}/context             → Codebase overview, check staleness
3. query({query: "<what you want to understand>"})  → Find related execution flows
4. context({name: "<symbol>"})            → Deep dive on specific symbol
5. READ gitnexus://repo/{name}/process/{name}      → Trace full execution flow
```

> If step 2 says "Index is stale" → run `node .gitnexus/run.cjs analyze` in terminal.

## Checklist

```
- [ ] READ gitnexus://repo/{name}/context
- [ ] query for the concept you want to understand
- [ ] Review returned processes (execution flows)
- [ ] context on key symbols for callers/callees
- [ ] READ process resource for full execution traces
- [ ] Read source files for implementation details
```

## Resources

| Resource                                | What you get                                            |
| --------------------------------------- | ------------------------------------------------------- |
| `gitnexus://repo/{name}/context`        | Stats, staleness warning (~150 tokens)                  |
| `gitnexus://repo/{name}/clusters`       | All functional areas with cohesion scores (~300 tokens) |
| `gitnexus://repo/{name}/cluster/{name}` | Area members with file paths (~500 tokens)              |
| `gitnexus://repo/{name}/process/{name}` | Step-by-step execution trace (~200 tokens)              |

## Tools

**query** — find execution flows related to a concept:

```
query({query: "payment processing"})
→ Processes: CheckoutFlow, RefundFlow, WebhookHandler
→ Symbols grouped by flow with file locations
```

**context** — 360-degree view of a symbol:

```
context({name: "validateUser"})
→ Incoming calls: loginHandler, apiMiddleware
→ Outgoing calls: checkToken, getUserById
→ Processes: LoginFlow (step 2/5), TokenRefresh (step 1/3)
```

## Example: "How does payment processing work?"

```
1. READ gitnexus://repo/my-app/context       → 918 symbols, 45 processes
2. query({query: "payment processing"})
   → CheckoutFlow: processPayment → validateCard → chargeStripe
   → RefundFlow: initiateRefund → calculateRefund → processRefund
3. context({name: "processPayment"})
   → Incoming: checkoutHandler, webhookHandler
   → Outgoing: validateCard, chargeStripe, saveTransaction
4. Read src/payments/processor.ts for implementation details
```

<<<END>>>

<<<FILE .claude/skills/gitnexus/gitnexus-impact-analysis/SKILL.md>>>
---
name: gitnexus-impact-analysis
description: "Use when the user wants to know what will break if they change something, or needs safety analysis before editing code. Examples: \"Is it safe to change X?\", \"What depends on this?\", \"What will break?\""
---

# Impact Analysis with GitNexus

## When to Use

- "Is it safe to change this function?"
- "What will break if I modify X?"
- "Show me the blast radius"
- "Who uses this code?"
- Before making non-trivial code changes
- Before committing — to understand what your changes affect

## Workflow

```
1. impact({target: "X", direction: "upstream"})  → What depends on this
2. READ gitnexus://repo/{name}/processes                   → Check affected execution flows
3. detect_changes()                               → Map current git changes to affected flows
4. Assess risk and report to user
```

> If "Index is stale" → run `node .gitnexus/run.cjs analyze` in terminal.

## Checklist

```
- [ ] impact({target, direction: "upstream"}) to find dependents
- [ ] Review d=1 items first (these WILL BREAK)
- [ ] Check high-confidence (>0.8) dependencies
- [ ] READ processes to check affected execution flows
- [ ] detect_changes() for pre-commit check
- [ ] Assess risk level and report to user
```

## Understanding Output

| Depth | Risk Level       | Meaning                  |
| ----- | ---------------- | ------------------------ |
| d=1   | **WILL BREAK**   | Direct callers/importers |
| d=2   | LIKELY AFFECTED  | Indirect dependencies    |
| d=3   | MAY NEED TESTING | Transitive effects       |

## Risk Assessment

| Affected                       | Risk     |
| ------------------------------ | -------- |
| <5 symbols, few processes      | LOW      |
| 5-15 symbols, 2-5 processes    | MEDIUM   |
| >15 symbols or many processes  | HIGH     |
| Critical path (auth, payments) | CRITICAL |

## Tools

**impact** — the primary tool for symbol blast radius:

```
impact({
  target: "validateUser",
  direction: "upstream",
  minConfidence: 0.8,
  maxDepth: 3
})

→ d=1 (WILL BREAK):
  - loginHandler (src/auth/login.ts:42) [CALLS, 100%]
  - apiMiddleware (src/api/middleware.ts:15) [CALLS, 100%]

→ d=2 (LIKELY AFFECTED):
  - authRouter (src/routes/auth.ts:22) [CALLS, 95%]
```

**detect_changes** — git-diff based impact analysis:

```
detect_changes({scope: "staged"})

→ Changed: 5 symbols in 3 files
→ Affected: LoginFlow, TokenRefresh, APIMiddlewarePipeline
→ Risk: MEDIUM
```

## Example: "What breaks if I change validateUser?"

```
1. impact({target: "validateUser", direction: "upstream"})
   → d=1: loginHandler, apiMiddleware (WILL BREAK)
   → d=2: authRouter, sessionManager (LIKELY AFFECTED)

2. READ gitnexus://repo/my-app/processes
   → LoginFlow and TokenRefresh touch validateUser

3. Risk: 2 direct callers, 2 processes = MEDIUM
```

<<<END>>>

<<<FILE .claude/skills/gitnexus/gitnexus-debugging/SKILL.md>>>
---
name: gitnexus-debugging
description: "Use when the user is debugging a bug, tracing an error, or asking why something fails. Examples: \"Why is X failing?\", \"Where does this error come from?\", \"Trace this bug\""
---

# Debugging with GitNexus

## When to Use

- "Why is this function failing?"
- "Trace where this error comes from"
- "Who calls this method?"
- "This endpoint returns 500"
- Investigating bugs, errors, or unexpected behavior

## Workflow

```
1. query({query: "<error or symptom>"})            → Find related execution flows
2. context({name: "<suspect>"})                    → See callers/callees/processes
3. READ gitnexus://repo/{name}/process/{name}                → Trace execution flow
4. cypher({query: "MATCH path..."})                 → Custom traces if needed
```

> If "Index is stale" → run `node .gitnexus/run.cjs analyze` in terminal.

## Checklist

```
- [ ] Understand the symptom (error message, unexpected behavior)
- [ ] query for error text or related code
- [ ] Identify the suspect function from returned processes
- [ ] context to see callers and callees
- [ ] Trace execution flow via process resource if applicable
- [ ] cypher for custom call chain traces if needed
- [ ] Read source files to confirm root cause
```

## Debugging Patterns

| Symptom              | GitNexus Approach                                          |
| -------------------- | ---------------------------------------------------------- |
| Error message        | `query` for error text → `context` on throw sites |
| Wrong return value   | `context` on the function → trace callees for data flow    |
| Intermittent failure | `context` → look for external calls, async deps            |
| Performance issue    | `context` → find symbols with many callers (hot paths)     |
| Recent regression    | `detect_changes` to see what your changes affect           |

## Tools

**query** — find code related to error:

```
query({query: "payment validation error"})
→ Processes: CheckoutFlow, ErrorHandling
→ Symbols: validatePayment, handlePaymentError, PaymentException
```

**context** — full context for a suspect:

```
context({name: "validatePayment"})
→ Incoming calls: processCheckout, webhookHandler
→ Outgoing calls: verifyCard, fetchRates (external API!)
→ Processes: CheckoutFlow (step 3/7)
```

**cypher** — custom call chain traces:

```cypher
MATCH path = (a)-[:CodeRelation {type: 'CALLS'}*1..2]->(b:Function {name: "validatePayment"})
RETURN [n IN nodes(path) | n.name] AS chain
```

## Example: "Payment endpoint returns 500 intermittently"

```
1. query({query: "payment error handling"})
   → Processes: CheckoutFlow, ErrorHandling
   → Symbols: validatePayment, handlePaymentError

2. context({name: "validatePayment"})
   → Outgoing calls: verifyCard, fetchRates (external API!)

3. READ gitnexus://repo/my-app/process/CheckoutFlow
   → Step 3: validatePayment → calls fetchRates (external)

4. Root cause: fetchRates calls external API without proper timeout
```

<<<END>>>

<<<FILE .claude/skills/gitnexus/gitnexus-refactoring/SKILL.md>>>
---
name: gitnexus-refactoring
description: "Use when the user wants to rename, extract, split, move, or restructure code safely. Examples: \"Rename this function\", \"Extract this into a module\", \"Refactor this class\", \"Move this to a separate file\""
---

# Refactoring with GitNexus

## When to Use

- "Rename this function safely"
- "Extract this into a module"
- "Split this service"
- "Move this to a new file"
- Any task involving renaming, extracting, splitting, or restructuring code

## Workflow

```
1. impact({target: "X", direction: "upstream"})  → Map all dependents
2. query({query: "X"})                            → Find execution flows involving X
3. context({name: "X"})                           → See all incoming/outgoing refs
4. Plan update order: interfaces → implementations → callers → tests
```

> If "Index is stale" → run `node .gitnexus/run.cjs analyze` in terminal.

## Checklists

### Rename Symbol

```
- [ ] rename({symbol_name: "oldName", new_name: "newName", dry_run: true}) — preview all edits
- [ ] Review graph edits (high confidence) and ast_search edits (review carefully)
- [ ] If satisfied: rename({..., dry_run: false}) — apply edits
- [ ] detect_changes() — verify only expected files changed
- [ ] Run tests for affected processes
```

### Extract Module

```
- [ ] context({name: target}) — see all incoming/outgoing refs
- [ ] impact({target, direction: "upstream"}) — find all external callers
- [ ] Define new module interface
- [ ] Extract code, update imports
- [ ] detect_changes() — verify affected scope
- [ ] Run tests for affected processes
```

### Split Function/Service

```
- [ ] context({name: target}) — understand all callees
- [ ] Group callees by responsibility
- [ ] impact({target, direction: "upstream"}) — map callers to update
- [ ] Create new functions/services
- [ ] Update callers
- [ ] detect_changes() — verify affected scope
- [ ] Run tests for affected processes
```

## Tools

**rename** — automated multi-file rename:

```
rename({symbol_name: "validateUser", new_name: "authenticateUser", dry_run: true})
→ 12 edits across 8 files
→ 10 graph edits (high confidence), 2 ast_search edits (review)
→ Changes: [{file_path, edits: [{line, old_text, new_text, confidence}]}]
```

**impact** — map all dependents first:

```
impact({target: "validateUser", direction: "upstream"})
→ d=1: loginHandler, apiMiddleware, testUtils
→ Affected Processes: LoginFlow, TokenRefresh
```

**detect_changes** — verify your changes after refactoring:

```
detect_changes({scope: "all"})
→ Changed: 8 files, 12 symbols
→ Affected processes: LoginFlow, TokenRefresh
→ Risk: MEDIUM
```

**cypher** — custom reference queries:

```cypher
MATCH (caller)-[:CodeRelation {type: 'CALLS'}]->(f:Function {name: "validateUser"})
RETURN caller.name, caller.filePath ORDER BY caller.filePath
```

## Risk Rules

| Risk Factor         | Mitigation                                |
| ------------------- | ----------------------------------------- |
| Many callers (>5)   | Use rename for automated updates |
| Cross-area refs     | Use detect_changes after to verify scope  |
| String/dynamic refs | query to find them               |
| External/public API | Version and deprecate properly            |

## Example: Rename `validateUser` to `authenticateUser`

```
1. rename({symbol_name: "validateUser", new_name: "authenticateUser", dry_run: true})
   → 12 edits: 10 graph (safe), 2 ast_search (review)
   → Files: validator.ts, login.ts, middleware.ts, config.json...

2. Review ast_search edits (config.json: dynamic reference!)

3. rename({symbol_name: "validateUser", new_name: "authenticateUser", dry_run: false})
   → Applied 12 edits across 8 files

4. detect_changes({scope: "all"})
   → Affected: LoginFlow, TokenRefresh
   → Risk: MEDIUM — run tests for these flows
```

<<<END>>>

<<<FILE .claude/skills/gitnexus/gitnexus-cli/SKILL.md>>>
---
name: gitnexus-cli
description: "Use when the user needs to run GitNexus CLI commands like analyze/index a repo, check status, clean the index, generate a wiki, or list indexed repos. Examples: \"Index this repo\", \"Reanalyze the codebase\", \"Generate a wiki\""
---

# GitNexus CLI Commands

Commands below use `node .gitnexus/run.cjs <command>` — the project-local runner `gitnexus analyze` drops next to the index. It auto-selects an available runner at call time (global `gitnexus`, else `pnpm dlx`, else `npx`), so no package-manager assumption and no global install is required.

> **Not analyzed yet, or `node .gitnexus/run.cjs` reports `Cannot find module`** (the gitignored runner is absent — e.g. a fresh clone or `git clean`)? (Re)generate it with `npx gitnexus analyze` from the project root. On **npm 11.x**, if `npx` crashes during install (`node.target is null`), install once with `npm i -g gitnexus` (then `gitnexus analyze`) or use `pnpm --allow-build=@ladybugdb/core --allow-build=gitnexus --allow-build=tree-sitter dlx gitnexus@latest analyze`. See [#1939](https://github.com/abhigyanpatwari/GitNexus/issues/1939).

## Commands

### analyze — Build or refresh the index

```bash
node .gitnexus/run.cjs analyze
```

Run from the project root. This parses all source files, builds the knowledge graph, writes it to `.gitnexus/`, and generates CLAUDE.md / AGENTS.md context files.

| Flag           | Effect                                                           |
| -------------- | ---------------------------------------------------------------- |
| `--force`      | Force full re-index even if up to date                           |
| `--embeddings` | Enable embedding generation for semantic search (off by default) |
| `--drop-embeddings` | Drop existing embeddings on rebuild. By default, an `analyze` without `--embeddings` preserves them. |

**When to run:** First time in a project, after major code changes, or when `gitnexus://repo/{name}/context` reports the index is stale. In Claude Code, a PostToolUse hook detects staleness after `git commit` and `git merge` and notifies the agent to run `analyze` — the hook does not run analyze itself, to avoid blocking the agent for up to 120s and risking KuzuDB corruption on timeout.

### status — Check index freshness

```bash
node .gitnexus/run.cjs status
```

Shows whether the current repo has a GitNexus index, when it was last updated, and symbol/relationship counts. Use this to check if re-indexing is needed.

### clean — Delete the index

```bash
node .gitnexus/run.cjs clean
```

Deletes the `.gitnexus/` directory and unregisters the repo from the global registry. Use before re-indexing if the index is corrupt or after removing GitNexus from a project.

| Flag      | Effect                                            |
| --------- | ------------------------------------------------- |
| `--force` | Skip confirmation prompt                          |
| `--all`   | Clean all indexed repos, not just the current one |

### wiki — Generate documentation from the graph

```bash
node .gitnexus/run.cjs wiki
```

Generates repository documentation from the knowledge graph using an LLM. Requires an API key (saved to `~/.gitnexus/config.json` on first use).

| Flag                | Effect                                    |
| ------------------- | ----------------------------------------- |
| `--force`           | Force full regeneration                   |
| `--model <model>`   | LLM model (default: minimax/minimax-m2.5) |
| `--base-url <url>`  | LLM API base URL                          |
| `--api-key <key>`   | LLM API key                               |
| `--concurrency <n>` | Parallel LLM calls (default: 3)           |
| `--gist`            | Publish wiki as a public GitHub Gist      |

### list — Show all indexed repos

```bash
node .gitnexus/run.cjs list
```

Lists all repositories registered in `~/.gitnexus/registry.json`. The MCP `list_repos` tool provides the same information.

## After Indexing

1. **Read `gitnexus://repo/{name}/context`** to verify the index loaded
2. Use the other GitNexus skills (`exploring`, `debugging`, `impact-analysis`, `refactoring`) for your task

## Troubleshooting

- **"Not inside a git repository"**: Run from a directory inside a git repo
- **Index is stale after re-analyzing**: Restart Claude Code to reload the MCP server
- **Embeddings slow**: Omit `--embeddings` (it's off by default) or set `OPENAI_API_KEY` for faster API-based embedding

<<<END>>>

<<<FILE .claude/skills/bug-ledger/SKILL.md>>>
---
name: bug-ledger
description: "Use when scaffolding or bootstrapping a bug-tracking ledger (a bugs/ directory) in a repo to record AI-introduced or AI-caught defects across sessions and tools. Examples: \"set up a bug ledger\", \"bootstrap bug tracking for this repo\", \"scaffold the bugs/ directory\", \"/bug-ledger-init\""
---

# Bug Ledger Bootstrap

Scaffold a per-tool, in-repo `bugs/` ledger so AI-introduced and AI-caught defects are tracked honestly across sessions and across tools. The ledger is committed to git; each entry carries a mandatory **Lesson** that feeds back into prompts and review checklists.

## When to Use

- The first session in a repo where you want to track AI-introduced or AI-caught defects honestly.
- The user runs `/bug-ledger-init`, or asks to "set up / bootstrap / scaffold a bug ledger."
- **Run once per repo.** This skill scaffolds the *system*; it does NOT file individual bugs. Filing a bug is a normal edit against `bugs/_template.md` once the scaffold exists.

## One-Shot Caveat

This is a **one-shot bootstrap**. Before writing anything, run the idempotency check (Step 2): if `bugs/` already exists, STOP and report — never clobber an existing ledger.

## Parameters

These arrive from `/bug-ledger-init` (or infer them from the request, falling back to defaults):

| Param | Default | Meaning |
|---|---|---|
| `TOOL_DIR_NAME` | `claude` | Subdirectory under `bugs/` holding this tool's ledger. Use `cursor`, `aider`, `gemini`, `codex`, etc. for other tools. |
| `INCLUDE_REGEN_SCRIPT` | `no` | `yes` only for Node/TS repos that would welcome a `bugs:metrics` script. `no` keeps the bootstrap portable; metrics are maintained by hand. |

## Step 1 — Read Repo Conventions First (mandatory)

Before writing a single file, read the target repo's `README.md` and any existing `AGENTS.md` / `CLAUDE.md` / `CONTRIBUTING.md` to learn its **indentation, package manager (npm/pnpm/yarn/bun), doc tone, and heading style**. The agent-guide paragraph (Step 4) and the package.json wiring (Step 5) must match what you observe.

**Repo root = the current working directory** the skill runs in (the receiving repo). Do NOT walk up to a parent/meta repo and do NOT recurse into sub-packages. Scaffold exactly one `bugs/` at the cwd. If the cwd looks like a monorepo root with independent sub-packages, note it in the finish summary and let the operator re-run per package.

## Step 2 — Idempotency Check (before any write)

If `bugs/` already exists in the repo root: **STOP.** Report what's already there (presence of `README.md`, `_template.md`, and any `<dir>/METRICS.md` + entry count) and exit without modifying anything. Re-running is a no-op-with-report, never destructive.

## Step 3 — Create Scaffold Files

This skill bundles its payload as template assets under `templates/` (sibling to this file). Emit them with the deterministic substitution rule below — **no paraphrasing, no reformatting.**

| Source asset | Destination | Treatment |
|---|---|---|
| `templates/README.md.tmpl` | `bugs/README.md` | substitute (see rule) |
| `templates/bug-template.md` | `bugs/_template.md` | **byte-stable copy** — do NOT touch |
| `templates/METRICS.md.tmpl` | `bugs/<TOOL_DIR_NAME>/METRICS.md` | substitute (see rule) |

**Substitution rule (apply per file):**

1. **`bug-template.md` → copy byte-for-byte.** Do not scan it for tokens, do not reformat, do not "improve" it. Its YAML frontmatter is a frozen schema that peer tool dirs depend on.
2. **`*.tmpl` files:**
   a. Replace every literal `<TOOL_DIR_NAME>` with the resolved value (default `claude`).
   b. For each conditional pair, keep the branch selected by `INCLUDE_REGEN_SCRIPT` and delete the other — **markers always stripped**, never leave `{{...}}` in output:
      - `INCLUDE_REGEN_SCRIPT=yes` → keep the inner text of each `{{IF SCRIPT: … }}`, delete each `{{IF NO SCRIPT: … }}` block entirely.
      - `INCLUDE_REGEN_SCRIPT=no` → the inverse.
   c. Write to the destination with the `.tmpl` suffix dropped.

The only placeholders that may appear in `templates/` are `<TOOL_DIR_NAME>`, `{{IF SCRIPT: }}`, and `{{IF NO SCRIPT: }}`. If you think you need another, stop and ask — don't invent ad-hoc syntax.

The README documents the bug-file naming for future entries: `BUG-YYYY-MM-DD-NNN.md`, where `NNN` is zero-padded 3-digit, incrementing within the day from `001`.

## Step 4 — Append to the Agent Guide

Append a short "Bug ledger" section pointing at `bugs/README.md` to the receiving repo's main agent guide. **Host-file precedence:**

1. `AGENTS.md` (if it exists) → 2. else `CLAUDE.md` → 3. else `CONTRIBUTING.md` → 4. else add a "Bug ledger" heading near the bottom of `README.md`.
5. If **none** of the four exist, create `AGENTS.md` containing just the paragraph, and say so in the summary.

Paragraph to add (match the host file's heading depth and style observed in Step 1):

> ## Bug ledger
>
> `bugs/` at the repo root is a per-tool, append-mostly record of defects introduced, detected, or resolved during work in this repo. The discipline is documented in [`bugs/README.md`](./bugs/README.md). Short version: when a bug escapes a session (caught in CI, by a reviewer, by the user, or in the next session), the agent that introduced or detected or resolved it must file or update a `BUG-YYYY-MM-DD-NNN.md` entry **in the same session as the discovery** and update the matching `METRICS.md` totals. Every entry has a "Lesson" section that informs the agent prompts and review checklists going forward.

## Step 5 — Optional Regen Script (only if INCLUDE_REGEN_SCRIPT=yes)

Skip this step entirely when `INCLUDE_REGEN_SCRIPT=no`.

When `yes`:
- Copy `templates/regen-bug-metrics.ts` → `scripts/regen-bug-metrics.ts`.
- Add a `"bugs:metrics"` entry to the `scripts` block of `package.json`:
  ```json
  "scripts": {
    "bugs:metrics": "tsx scripts/regen-bug-metrics.ts"
  }
  ```
- **No new dependencies.** Use only Node built-ins (the bundled script already does). Pick an already-present runner: prefer `tsx`; else `node --experimental-strip-types` (Node 22+); else `ts-node`. If none is available, rename the asset to `scripts/regen-bug-metrics.mjs` (plain JS — strip the `: type` annotations) and wire `"bugs:metrics": "node scripts/regen-bug-metrics.mjs"`.
- Guards: if there is no `package.json`, **skip the script and warn** (don't create a stray `scripts/`). If a `bugs:metrics` script already exists, **don't overwrite** — warn and leave it.

## Step 6 — STOP. Do Not Commit.

Hard rules — non-negotiable:

- **Don't commit, don't push, don't open a PR.** Hand the diff back to the operator for review.
- **Don't backfill** historical bugs from git history — the ledger starts fresh from today.
- **Don't add CI enforcement** of the ledger. Today the discipline is honour-system; CI is a separate decision.
- **Don't alter `_template.md`'s frontmatter shape.** Other tools adopting this pattern in peer dirs depend on the schema staying stable.
- The **"Lesson" section is mandatory** on every filed entry (documented in the README + template) — if a future filer can't articulate a lesson, the bug doesn't belong in the ledger.

## Finish Summary

Report:
- Which files you created (full paths).
- Which agent guide you appended to (and which one you picked + why), or that you created `AGENTS.md` as a fallback.
- Whether you generated the regen script (and which runner you wired, or why you skipped/downgraded it).
- The resolved `TOOL_DIR_NAME`.
- Anything in the receiving repo that surprised you and might affect how the operator runs this discipline (e.g. "this repo uses Bun, so I wired `bun run bugs:metrics`"; or "monorepo root — re-run per package").
- The explicit handoff: **review the diff and commit when ready.**

## What Counts as a Bug Worth Filing

So the scaffolded README and the filing agent agree on signal vs noise:

- **File it:** shipped (committed) code or content that was wrong; a bug found in code from a previous session even if you didn't write it; an introduced-and-resolved-in-one-session bug only if it took non-trivial back-and-forth or risked shipping.
- **Don't file it:** a typo fixed in the same edit; a compiler-caught type error fixed next iteration; a draft mistake the reviewer catches before commit; lint nits, style preferences, or speculative "could be cleaner" notes.

The point is to track what *escapes* — things that, but for some catch, would have shipped wrong. In-session noise buries the signal.

<<<END>>>

<<<FILE .claude/skills/bug-ledger/templates/bug-template.md>>>
---
id: BUG-YYYY-MM-DD-NNN
title: <one short sentence — what's wrong, not what fixed it>
severity: blocker | major | minor | trivial
status: open | resolved | wontfix
introducedBy: <tool-name> | human | unknown
introducedByAgent: <subagent-name-if-any> | n/a
introducedAt: YYYY-MM-DD
introducedIn: <commit-sha or PR url, optional>
detectedBy: self | reviewer-agent | ci | human | user
detectedAt: YYYY-MM-DD
resolvedBy: <empty until resolved>
resolvedByAgent: <empty until resolved>
resolvedAt: <empty until resolved>
resolvedIn: <empty until resolved>
category: typo | logic | security | regression | type-error | content | dependency | ux | other
filesAffected: [path/to/file.ts]
---

## What happened

<2–4 sentences describing the symptom — what the user, build, or reviewer actually saw. Be specific.>

## Root cause

<1–2 paragraphs. What in the code or content actually caused this — the *why*, not just the *where*.>

## How it was caught

<Where detection happened: agent review, CI failure, click-through, user report, etc.>

## Fix

<What changed. Diff summary in prose, not the full diff. Reference commit SHA in `resolvedIn`.>

## Lesson

<One actionable takeaway — the rule, check, or prompt change that would prevent this next time. The most important section. If you can't articulate a lesson, this bug doesn't belong in the ledger.>

<<<END>>>

<<<FILE .claude/skills/bug-ledger/templates/README.md.tmpl>>>
# Bug ledger

A per-tool, in-repo, append-mostly record of bugs introduced, detected, or resolved while working on this project. Committed to git so it's shared across sessions, tools, and contributors.

## Why this exists

- **Honest accounting.** AI tools make mistakes. A visible ledger forces honesty and beats pretending the slate is clean.
- **Learning loop.** Each entry's "Lesson" feeds back into agent prompts, review checklists, and CI rules so the same mistake isn't shipped twice.
- **Quality over time.** Aggregated metrics show whether tooling is improving or regressing — the only way to judge that is to count.

## Layout

```
bugs/
├── README.md                # this file
├── _template.md             # copy when filing a new bug
└── <TOOL_DIR_NAME>/         # bugs touched by this tool
    ├── METRICS.md           # aggregated counts for this tool's ledger
    └── BUG-YYYY-MM-DD-NNN.md
```

When other AI tools start being used, each gets its own peer directory (`bugs/gemini/`, `bugs/cursor/`, etc.). Each tool maintains its own ledger.

Bugs **not** attributable to a specific tool — pre-existing in the repo, or discovered by humans during code review — go in `bugs/` directly (no subdirectory) with `introducedBy: unknown` or `introducedBy: human`.

## When to file an entry

The agent or human that introduces, detects, or resolves a bug **must** file or update the entry **in the same session as the discovery**. Filing later means it doesn't get filed.

| Trigger | Action |
|---|---|
| You shipped (committed) a bug, caught later in CI / review / next session | Create `bugs/<TOOL_DIR_NAME>/BUG-YYYY-MM-DD-NNN.md` with status `open`. Fill in `introducedBy*`, `detectedBy*`, root cause. |
| You spotted a bug you didn't write | File it. Use `unknown` for `introducedBy*` if the source isn't traceable. |
| You resolved a bug | Update its frontmatter (`status: resolved`, `resolvedBy*`, `resolvedAt`, `resolvedIn`). Update `METRICS.md` totals in the same commit. |
| You triaged a bug as out of scope | Set `status: wontfix` with a brief reason in the Fix section. |

### What counts as a bug worth filing

**Yes, file it:**
- Shipped (committed) code or content that turned out to be wrong.
- Bug found in code from a previous session, even if you didn't write it.
- Bug introduced and resolved within one session **only if** it took non-trivial back-and-forth or risked shipping (e.g. a security check that almost merged broken).

**No, don't file:**
- A typo immediately corrected in the same edit.
- A type error caught by the compiler and fixed in the next iteration.
- A draft whose mistakes the reviewer catches before commit.

The point is to track what *escapes* — things that, but for some catch, would have shipped wrong. In-session noise just buries the signal.

## Filing format

1. Copy `_template.md` to `bugs/<TOOL_DIR_NAME>/BUG-YYYY-MM-DD-NNN.md`. `NNN` increments within the day, zero-padded (`001`, `002`, …).
2. Fill in **all** frontmatter fields. `<empty until resolved>` placeholders are fine for unresolved bugs; replace them when you resolve.
3. Write the prose sections. Keep them tight — 1–4 sentences per section, no narrative essays.
4. The **Lesson** section is non-optional. If you can't articulate a lesson, the bug isn't useful to the ledger.
5. Update `bugs/<TOOL_DIR_NAME>/METRICS.md` in the same commit. {{IF SCRIPT: regenerate via `pnpm run bugs:metrics`; don't hand-edit}}{{IF NO SCRIPT: maintain by hand — bump the totals at the top of the file}}.

## What this ledger is not

- **Not a public roadmap or feature tracker.** This is for defects only — things that are wrong, not things you want to add.
- **Not a substitute for git history.** Resolved bugs reference commits; the ledger annotates, it doesn't duplicate.
- **Not a postmortem template.** For incidents that affect users, use a separate postmortem doc — the bug ledger is for code-level defects.

<<<END>>>

<<<FILE .claude/skills/bug-ledger/templates/METRICS.md.tmpl>>>
# <TOOL_DIR_NAME> bug ledger — metrics

> **Last updated:** YYYY-MM-DD — {{IF SCRIPT: auto-generated by `pnpm run bugs:metrics` — DO NOT EDIT BY HAND}}{{IF NO SCRIPT: maintained by hand; update on every file/resolve}}.
> **Source:** aggregated from `bugs/<TOOL_DIR_NAME>/BUG-*.md` files.

## Totals

| State | Count |
|---|---:|
| Open | 0 |
| Resolved | 0 |
| Won't fix | 0 |
| **Total tracked** | **0** |

## By severity

| Severity | Open | Resolved | Won't fix | Total |
|---|---:|---:|---:|---:|
| Blocker | 0 | 0 | 0 | 0 |
| Major | 0 | 0 | 0 | 0 |
| Minor | 0 | 0 | 0 | 0 |
| Trivial | 0 | 0 | 0 | 0 |

## By category

| Category | Count |
|---|---:|
| typo | 0 |
| logic | 0 |
| security | 0 |
| regression | 0 |
| type-error | 0 |
| content | 0 |
| dependency | 0 |
| ux | 0 |
| other | 0 |

<<<END>>>

<<<FILE .claude/skills/bug-ledger/templates/regen-bug-metrics.ts>>>
#!/usr/bin/env node
/**
 * regen-bug-metrics — aggregate the bug ledger into per-tool METRICS.md files.
 *
 * Zero dependencies: uses only Node built-ins (`node:fs`, `node:path`) and a small
 * fixed-shape YAML-frontmatter parser. Walks every `bugs/<tool>/BUG-*.md`, parses the
 * frontmatter between the leading `---` fences, aggregates counts by status, severity,
 * category, and introducing tool/agent, then rewrites each tool's `METRICS.md` in place —
 * preserving the "DO NOT EDIT BY HAND" banner and bumping the "Last updated" date.
 *
 * Exit 0 on success; non-zero with the offending file path on a parse failure.
 *
 * Run: `pnpm run bugs:metrics` (or `node --experimental-strip-types scripts/regen-bug-metrics.ts`).
 */
import { readdirSync, readFileSync, writeFileSync, statSync, existsSync } from "node:fs";
import { join } from "node:path";

const BUGS_DIR = "bugs";
const STATUSES = ["open", "resolved", "wontfix"] as const;
const SEVERITIES = ["blocker", "major", "minor", "trivial"] as const;
const CATEGORIES = [
  "typo", "logic", "security", "regression",
  "type-error", "content", "dependency", "ux", "other",
] as const;

type Status = (typeof STATUSES)[number];
type Severity = (typeof SEVERITIES)[number];
type Category = (typeof CATEGORIES)[number];

interface Frontmatter {
  status: string;
  severity: string;
  category: string;
  introducedBy: string;
}

/** Parse the leading `---` … `---` YAML frontmatter as flat key: value pairs. */
function parseFrontmatter(raw: string, file: string): Frontmatter {
  if (!raw.startsWith("---")) {
    fail(`no frontmatter fence at top of ${file}`);
  }
  const end = raw.indexOf("\n---", 3);
  if (end === -1) {
    fail(`unterminated frontmatter in ${file}`);
  }
  const body = raw.slice(3, end);
  const out: Record<string, string> = {};
  for (const line of body.split("\n")) {
    const trimmed = line.trim();
    if (trimmed === "" || trimmed.startsWith("#")) continue;
    const colon = trimmed.indexOf(":");
    if (colon === -1) continue;
    const key = trimmed.slice(0, colon).trim();
    const value = trimmed.slice(colon + 1).trim();
    out[key] = value;
  }
  return {
    status: (out.status ?? "open").toLowerCase(),
    severity: (out.severity ?? "minor").toLowerCase(),
    category: (out.category ?? "other").toLowerCase(),
    introducedBy: out.introducedBy ?? "unknown",
  };
}

function fail(message: string): never {
  console.error(`regen-bug-metrics: ${message}`);
  process.exit(1);
}

/** A tool ledger directory: any subdir of bugs/ that holds BUG-*.md files. */
function toolDirs(): string[] {
  if (!existsSync(BUGS_DIR)) fail(`no ${BUGS_DIR}/ directory — run the bootstrap first`);
  return readdirSync(BUGS_DIR)
    .filter((name) => {
      const p = join(BUGS_DIR, name);
      return statSync(p).isDirectory();
    })
    .sort();
}

function bugFiles(dir: string): string[] {
  return readdirSync(dir)
    .filter((n) => n.startsWith("BUG-") && n.endsWith(".md"))
    .sort();
}

function emptyCounts<T extends string>(keys: readonly T[]): Record<T, number> {
  return Object.fromEntries(keys.map((k) => [k, 0])) as Record<T, number>;
}

function normStatus(s: string): Status {
  return (STATUSES as readonly string[]).includes(s) ? (s as Status) : "open";
}
function normSeverity(s: string): Severity {
  return (SEVERITIES as readonly string[]).includes(s) ? (s as Severity) : "minor";
}
function normCategory(s: string): Category {
  return (CATEGORIES as readonly string[]).includes(s) ? (s as Category) : "other";
}

function renderMetrics(tool: string, entries: Frontmatter[]): string {
  const byStatus = emptyCounts(STATUSES);
  const byCategory = emptyCounts(CATEGORIES);
  const sevByStatus: Record<Severity, Record<Status, number>> = Object.fromEntries(
    SEVERITIES.map((sev) => [sev, emptyCounts(STATUSES)]),
  ) as Record<Severity, Record<Status, number>>;

  for (const e of entries) {
    const st = normStatus(e.status);
    const sev = normSeverity(e.severity);
    byStatus[st] += 1;
    byCategory[normCategory(e.category)] += 1;
    sevByStatus[sev][st] += 1;
  }

  const total = entries.length;
  const today = new Date().toISOString().slice(0, 10);

  const sevRows = SEVERITIES.map((sev) => {
    const r = sevByStatus[sev];
    const t = r.open + r.resolved + r.wontfix;
    const label = sev.charAt(0).toUpperCase() + sev.slice(1);
    return `| ${label} | ${r.open} | ${r.resolved} | ${r.wontfix} | ${t} |`;
  }).join("\n");

  const catRows = CATEGORIES.map((c) => `| ${c} | ${byCategory[c]} |`).join("\n");

  return `# ${tool} bug ledger — metrics

> **Last updated:** ${today} — auto-generated by \`pnpm run bugs:metrics\` — DO NOT EDIT BY HAND.
> **Source:** aggregated from \`bugs/${tool}/BUG-*.md\` files.

## Totals

| State | Count |
|---|---:|
| Open | ${byStatus.open} |
| Resolved | ${byStatus.resolved} |
| Won't fix | ${byStatus.wontfix} |
| **Total tracked** | **${total}** |

## By severity

| Severity | Open | Resolved | Won't fix | Total |
|---|---:|---:|---:|---:|
${sevRows}

## By category

| Category | Count |
|---|---:|
${catRows}
`;
}

function main(): void {
  let touched = 0;
  for (const tool of toolDirs()) {
    const dir = join(BUGS_DIR, tool);
    const files = bugFiles(dir);
    const entries = files.map((f) => parseFrontmatter(readFileSync(join(dir, f), "utf8"), join(dir, f)));
    writeFileSync(join(dir, "METRICS.md"), renderMetrics(tool, entries));
    console.log(`regen-bug-metrics: ${tool} → ${entries.length} entr${entries.length === 1 ? "y" : "ies"}`);
    touched += 1;
  }
  if (touched === 0) console.log("regen-bug-metrics: no tool ledgers found under bugs/");
}

main();

<<<END>>>

<<<FILE .vibe/README.md>>>
# .vibe

Root workspace for repo-level vibe, guard, and template material.

Structure:

- `builds/` for concrete build-oriented vibe packs
- `core/` for shared principles, guardrails, and reusable building blocks
- `templates/build/` for fuller build templates
- `templates/lite/` for lighter-weight starting templates

This scaffold is intentionally minimal.

<<<END>>>

<<<FILE .vibe/GUARDS.md>>>
# GUARDS

These are repository-level safety guards for the this monorepo.

This is a multi-service, multi-project repo.
Guards must therefore protect not only local code correctness, but also:

- service ownership
- cross-service contracts
- async schema stability
- rollout safety

If a change violates one of these guards, pause and escalate rather than pushing through with a local fix.

## Auth And Permissions

- Do not weaken auth or permission checks for convenience.
- Do not broaden scopes, route access, internal client access, or token trust rules without explicit review.
- Do not move auth logic into the wrong service.
  - `authentication-api` remains the primary auth authority.
- Do not assume upstream callers already enforced identity, ownership, or scope.
  - Re-check at the correct local boundary.
- Any change to:
  - JWT handling
  - OAuth flows
  - internal client credentials
  - auth filters
  - protected route behavior
  - permission evaluation
  must be treated as high-risk and reviewed accordingly.

## Data Integrity

- Do not change the owner of a piece of data casually.
- Do not bypass the service that owns a domain record just because another service can reach the database or a side effect more easily.
- Do not write partial updates that can leave financial, KYC, or account state inconsistent.
- When updating state that is read by other services, preserve existing invariants until all contract consumers are updated.
- Migrations and data backfills must be append-only in intent and reversible in operational planning where possible.
- If data correctness depends on order, uniqueness, or id generation, do not change that behavior without explicit validation and review.

## Idempotency

- Any operation that can be retried, replayed, or received more than once must be safe to execute more than once.
- Treat these flows as idempotency-sensitive by default:
  - payouts
  - refunds
  - transaction status sync
  - webhook handlers
  - Kafka consumers
  - BullMQ processors
  - scheduled jobs
- Do not add side effects before dedupe, correlation, or final-state checks are in place.
- If a flow already has an idempotency or correlation key, preserve it.
- If a flow lacks a clear dedupe boundary and introduces money movement or irreversible state, escalate before proceeding.

## External Contracts

- Do not change provider request or response mapping casually.
- Keep partner-specific DTOs and adapters isolated.
- Do not reuse one provider contract shape for another provider just because fields look similar.
- Any change to:
  - API request or response shape
  - webhook payload handling
  - provider status mapping
  - env contract
  - route path expected by other services or clients
  is a contract change and must be treated as such.
- Prefer additive changes first when compatibility matters.
- If compatibility cannot be preserved, require an explicit rollout plan.

## Retries And Timeouts

- Do not add retries without defining:
  - retry scope
  - retry limit
  - backoff behavior
  - failure outcome
  - observability
- Do not treat timeout as proof of failure in partner workflows where eventual completion is possible.
- Polling, webhooks, jobs, and callbacks that touch the same aggregate must have a clear source-of-truth precedence.
- Do not inherit queue or scheduler defaults silently when financial or identity-sensitive side effects are involved.
- If retry behavior can produce duplicates, review idempotency before shipping.

## Observability And Failure Handling

- Do not swallow failures in auth, payments, migrations, jobs, webhooks, or integrations.
- Failures must be:
  - logged with enough context to investigate
  - classified as expected, retriable, or terminal where possible
  - visible through existing logs, alerts, or metrics surfaces
- Log identifiers, not secrets.
  - Prefer transaction ids, account ids, webhook ids, queue job ids, or partner transaction numbers.
- Do not log raw secrets, full tokens, full KYC payloads, biometrics, or unnecessary full provider payloads.
- If a failure is intentionally ignored, say so explicitly in code or logs.

## Privacy And Secret Handling

- Never commit or expose secrets, private keys, tokens, or raw credential material.
- Never log raw PII, financial account details, biometric payloads, or sensitive identity documents.
- Do not move sensitive data into analytics, logs, error messages, or caches unless the system is explicitly designed for it.
- Treat `userdata-api` and auth-adjacent flows as privacy-critical by default.
- When handling config, use environment-backed or existing secure patterns.
  - Do not introduce new secret-loading conventions casually.

## Cross-Service Contracts

- In this repo, service boundaries are real.
- If a task changes a contract surface, identify every impacted service or client before implementation proceeds.
- Cross-service changes are required when a task changes:
  - API request or response shape
  - Kafka topic payloads
  - webhook semantics
  - auth scope assumptions
  - env contract assumptions
  - schema or migration sequencing that other services rely on
- Do not let one service become the accidental undocumented owner of another service's contract.
- Contract owners should remain explicit.

## Async Schema Stability

- Kafka, queue, webhook, and async payload changes must be compatibility-aware.
- Prefer additive payload evolution.
- Do not remove or rename fields that consumers may still rely on without a staged migration plan.
- Validate async payloads before side effects.
- Keep consumer code resilient to duplicate delivery, delayed delivery, and out-of-order delivery where the platform already exhibits those risks.
- If an async message can trigger money movement, identity changes, or irreversible actions, require stronger tests and review before release.

## Practical Escalation Triggers

Escalate immediately if a change:

- weakens auth or permission boundaries
- affects balances, payouts, refunds, or transaction state transitions
- changes schema or migration behavior
- changes API, event, or webhook contracts
- introduces new retries, new async side effects, or new duplicate-delivery risk
- changes privacy posture or secret-handling behavior
- crosses service ownership boundaries without a clear owner

## Ship Rule

Do not ship a change that fails one of these guards just because:

- the diff is small
- the local tests pass
- the code is “cleaner”
- the shortcut is temporary

In this repo, small diffs can still have large cross-service or financial impact.

<<<END>>>

<<<FILE .vibe/core/README.md>>>
# core

Use this folder for shared repo-level vibe material such as:

- principles
- invariants
- reusable guardrails
- naming or tone baselines

Keep files here generic enough to be reused by multiple builds or templates.

<<<END>>>

<<<FILE .vibe/core/VIBE.md>>>
# VIBE

## Framework Philosophy

This repository uses a structured execution model for high-risk, multi-service work.

The core philosophy is:

- plan before editing
- keep ownership boundaries clear
- make changes in the system that owns the behavior
- review independently
- leave behind artifacts that make future work safer and faster

This is a multi-service, multi-project monorepo.
That means the framework is not centered on one app or one delivery path.
It is centered on:

- service boundaries
- communication contracts
- shared standards
- explicit risk handling
- repeatable handoff between planning, implementation, review, and recap

The goal is not ceremony for its own sake.
The goal is to reduce avoidable regressions in auth, payments, migrations, queues, webhooks, integrations, and cross-service changes.

## Lifecycle

The expected lifecycle is:

1. planning
2. implementation
3. review
4. recap

### Planning

Planning starts from the user request.

For non-trivial work, the Project Manager role should convert the request into a planning packet with:

- user story
- business value
- acceptance criteria
- impacted services
- risks
- implementation tier
- reviewer path

Planning also determines:

- which service or app owns the change
- whether the change is local or cross-service
- whether the work belongs with junior, mid, lead, or architect level agents
- which standards and local docs apply

### Implementation

Implementation should follow the approved story and acceptance criteria.

The implementer should:

- work inside the correct ownership boundary
- follow the nearest local `AGENTS.md`
- use the applicable language and framework standards
- update tests and docs when behavior changes
- escalate if the scope, risk, or ownership changes mid-task

Implementation is expected to stay aligned with the planned service boundaries and contract assumptions.

### Review

Review is a separate stage, not a quick self-check at the end.

The reviewer checks:

- correctness against the user story
- project guards
- language standards
- framework standards
- regression risk
- missing tests
- rollout or contract risk

Review should be findings-first and should prefer an independent review path when possible.

### Recap

Recap is the closeout stage.

The recap should capture:

- what changed
- which services or apps were affected
- what was verified
- what residual risks remain
- whether durable docs, memory, or context artifacts should be updated

Recap is how work becomes easier to understand later instead of disappearing into code diffs alone.

## Purpose Of Each Artifact

### `AGENTS.md`

Defines operating rules, repo shape, boundaries, and local override behavior.

Use it to answer:

- what governs this area
- what the ownership boundaries are
- what local constraints override root behavior

### `CLAUDE.md`

Defines how to operate in practice.

Use it to answer:

- what to read first
- how to plan
- how to implement
- how to review
- which commands are commonly used

### `.claude/context/`

Stores human-readable repo and service reference material.

Use it to answer:

- how a service is structured
- what APIs exist
- what data models exist
- what integrations exist
- where risky areas live

### `.claude/standards/`

Stores language and framework standards.

Use it to answer:

- how code in this stack should be shaped
- what boundaries and patterns are preferred
- which anti-patterns should be avoided

### `.claude/agents/roles/`

Defines role behavior.

Use it to answer:

- what PM, implementer, lead, architect, and reviewer roles are supposed to do
- what their decision boundaries are
- when they should escalate

### `.claude/agents/rules/`

Defines routing and review rules.

Use it to answer:

- which implementation tier should take the task
- which review path should be used

### `.vibe/`

Defines process framing, guard interaction, and reusable workflow expectations.

Use it to answer:

- how the repo wants work to flow
- how planning, implementation, review, and recap fit together
- how artifacts reinforce each other

## How Guard Checks Fit Into The Flow

Guard checks are not a separate optional add-on.
They fit into every stage of the lifecycle.

### During Planning

Guards help determine:

- whether the task is higher risk than it first appears
- whether multiple services or contracts are involved
- whether the implementation tier needs to be raised
- whether reviewer depth needs to increase

### During Implementation

Guards help enforce:

- service ownership
- contract safety
- standard compliance
- data integrity expectations
- safe behavior in auth, payments, migrations, jobs, and integrations

If an implementer discovers a violated guard or hidden risk, the work should escalate rather than continue under the old assumption set.

### During Review

Guards are checked explicitly.

The reviewer should verify that the change:

- matches the story
- respects repo and service rules
- respects language and framework standards
- does not create hidden rollout or contract risk

### During Recap

Guard outcomes should be reflected in the closeout:

- what was validated
- what remains risky
- what future agents need to remember

## PM, Implementer, And Reviewer Interaction

### PM Role

The PM role is responsible for framing the work.

The PM should:

- translate the user request into a user story
- define business value
- define acceptance criteria
- identify impacted services
- identify risks
- recommend implementation tier
- recommend reviewer path

The PM sets direction, but does not replace implementation or review.

### Implementer Role

The implementer role is responsible for carrying out the change in the correct stack and ownership boundary.

The implementer should:

- follow the PM-created story
- use the correct stack-role profile
- follow local `AGENTS.md` and standards
- update tests and docs as needed
- escalate if the task becomes broader, riskier, or more ambiguous than planned

The implementer should not silently redefine the story or expand service boundaries on the fly.

### Reviewer Role

The reviewer role is responsible for independently testing the change against intent, guards, and risk.

The reviewer should:

- review against the story, not just the diff
- evaluate standards and guards
- identify regressions and missing tests
- call out rollout or contract risk
- recommend approval, fixes, or escalation

### Interaction Pattern

The intended interaction is:

1. PM frames the work
2. implementer executes inside that frame
3. reviewer evaluates the result independently
4. recap records what changed and what was verified

If the implementer discovers the story is wrong or incomplete:

- pause
- update the PM framing or escalate
- do not quietly improvise a new scope

If the reviewer discovers that the planned story missed a major boundary or risk:

- escalate to lead or architect as needed
- do not approve just because the code is internally consistent

## Practical Summary

This repo’s framework is built for coordinated, high-signal work in a multi-service monorepo.

The expected pattern is:

- PM creates the story
- implementer works in the correct ownership boundary
- guards are checked throughout
- reviewer validates independently
- recap records the result

That is the intended vibe of the repository.

<<<END>>>

<<<FILE .vibe/templates/build/README.md>>>
# build templates

Use this folder for richer build-oriented templates.

These templates can include more structure, stronger defaults, and more opinionated scaffolding than the lite templates.

<<<END>>>

<<<FILE .vibe/templates/build/GOAL.md>>>
# GOAL

## Summary

- What is being changed:
- Why it matters:
- Who benefits:

## User Story

- As a:
- I want:
- So that:

## Business Value

- Customer value:
- Operator or internal value:
- Risk reduction or compliance value:

## Acceptance Criteria

- [ ]
- [ ]
- [ ]

## Impacted Services Or Apps

- Primary owner:
- Additional impacted systems:

## Risks

- Technical risk:
- Contract risk:
- Rollout risk:

## Tier And Review Path

- Recommended implementation tier:
- Recommended reviewer path:

<<<END>>>

<<<FILE .vibe/templates/build/DESIGN.md>>>
# DESIGN

## Current State

- Existing behavior:
- Current owner:
- Current constraints:

## Proposed Design

- New or changed behavior:
- Ownership boundary:
- Data or contract impact:

## Interfaces And Contracts

- API changes:
- Event changes:
- Webhook changes:
- Schema or migration changes:

## Risks And Tradeoffs

- Tradeoff 1:
- Tradeoff 2:
- Tradeoff 3:

## Notes

- Things future editors must preserve:

<<<END>>>

<<<FILE .vibe/templates/build/PLAN.md>>>
# PLAN

## Scope

- In scope:
- Out of scope:

## Approach

- Proposed implementation path:
- Why this path:
- Alternatives considered:

## Dependencies

- Required docs:
- Required services or apps:
- Required contracts or migrations:

## Sequence

1. 
2. 
3. 

## Escalation Points

- Boundary decisions:
- Risk thresholds:
- Cases that should pause implementation:

<<<END>>>

<<<FILE .vibe/templates/build/TASKS.md>>>
# TASKS

## Work Breakdown

- [ ] Task 1
- [ ] Task 2
- [ ] Task 3

## Ownership

- PM:
- Implementer:
- Reviewer:

## Service Or App Mapping

- Service or app:
  - Tasks:
- Service or app:
  - Tasks:

## Status Notes

- Blockers:
- Open questions:
- Follow-ups:

<<<END>>>

<<<FILE .vibe/templates/build/TEST_PLAN.md>>>
# TEST PLAN

## Test Scope

- Unit:
- Integration:
- End-to-end or workflow:
- Manual verification:

## Required Coverage

- Happy path:
- Failure path:
- Edge cases:
- Regression-sensitive paths:

## Service Or App Verification

- Service or app:
  - Checks:
- Service or app:
  - Checks:

## Signoff Criteria

- [ ]
- [ ]
- [ ]

<<<END>>>

<<<FILE .vibe/templates/build/REVIEW.md>>>
# REVIEW

## Review Inputs

- User story:
- Acceptance criteria:
- Changed services or apps:
- Reviewer:

## Review Checklist

- [ ] Correctness against user story
- [ ] Project guards
- [ ] Language standards
- [ ] Framework standards
- [ ] Regression risk
- [ ] Missing tests
- [ ] Rollout or contract risk

## Findings

- Severity:
  - Finding:
- Severity:
  - Finding:

## Open Questions

- 

## Review Outcome

- Approved:
- Changes requested:
- Escalation needed:

<<<END>>>

<<<FILE .vibe/templates/build/SHIP.md>>>
# SHIP

## Release Scope

- What is shipping:
- What is not shipping:

## Rollout Notes

- Deploy order:
- Feature flags or gating:
- Config changes:
- Migration timing:

## Operational Checks

- Logs to monitor:
- Metrics to monitor:
- Alerts to monitor:

## Backout Plan

- Revert path:
- Rollback constraints:
- Data recovery concerns:

## Ship Decision

- Ready to ship:
- Blockers:

<<<END>>>

<<<FILE .vibe/templates/build/RECAP.md>>>
# RECAP

## What Changed

- Summary:
- Services or apps touched:

## What Was Verified

- Tests run:
- Manual checks:
- Review path used:

## Risks Or Follow-Ups

- Residual risks:
- Deferred work:
- Docs or memory updates needed:

## Final Notes

- Lessons learned:
- Things future agents should know:

<<<END>>>

<<<FILE .vibe/templates/lite/README.md>>>
# lite templates

Use this folder for lightweight starter templates.

These should stay compact and easy to adapt for early-stage or low-ceremony setups.

<<<END>>>

<<<FILE .vibe/templates/lite/GOAL.md>>>
# GOAL

## Summary

- What is being changed:
- Why:

## Acceptance Criteria

- [ ]
- [ ]

## Impacted Area

- Service or app:

<<<END>>>

<<<FILE .vibe/templates/lite/TASKS.md>>>
# TASKS

- [ ] Task 1
- [ ] Task 2
- [ ] Task 3

## Notes

- 

<<<END>>>

<<<FILE .vibe/templates/lite/RECAP.md>>>
# RECAP

## Done

- What changed:

## Verified

- 

## Follow-Up

- 

<<<END>>>

<<<FILE .vibe/builds/README.md>>>
# builds

Use this folder for concrete build-specific vibe packs, presets, or assembled guidance sets.

Add build-focused files here when a repeatable repo pattern needs its own packaged guidance.

<<<END>>>

---

# Part 3 — Project-Specific Scaffolding (adapt per repo)

These files define the **content layer** and **machine config**. The *structure and conventions* are reusable; the *contents are the project-specific*. For a new repo:

- `.claude/project-config.md` — rewrite build/test/lint commands, services, auth boundaries, model-tier mapping for the new repo's stack. (The embedded copy still shows stale the project paths — use it only as a shape reference.)
- `.mcp.json` / `.codex/` — point MCP servers at the new repo.
- `.claude/context/**` — **regenerate**. One README per category plus one filled example (`account-service`) is embedded to show the expected shape. Create one file per real service/app in the new repo. Use `repomix` to generate code packs and GitNexus for graph/impact, then write the human-readable docs.
- `.claude/context/builds/INDEX.md` — keep as the canonical build-recap index; entries accrue as `/build-recap` runs.

Directories to create even if empty (so the pipeline has somewhere to write):
`.claude/context/{services,api-catalogs,data-models,integrations,repomix/services,builds}`, `.vibe/builds`, `.claude/projects/<slug>/memory`, `bugs/` (via `/bug-ledger-init`).


<<<FILE .claude/project-config.md>>>
# Project Config

## Monorepo Command Rule

There is no single root build or test command for this repository.
Run commands from the owning deployable unit.

## Build Commands

Spring Boot services:

- `account-service`: `./gradlew build`
- `authentication-api`: `./gradlew build`
- `couponcode-service`: `./gradlew build`
- `notification-service`: `./gradlew build`
- `transaction-service`: `./gradlew build`
- `userdata-api`: `./gradlew build`

Node and web projects:

- `connector-service`: `npm run build`
- `admin-app`: `npm run build`
- `web-app`: `npm run build`

Flutter:

- `mobile-app`: `flutter build apk --debug`
  - use a more specific platform build only when the task requires it

## Test Commands

Spring Boot services:

- `account-service`: `./gradlew test`
- `authentication-api`: `./gradlew test`
- `couponcode-service`: `./gradlew test`
- `notification-service`: `./gradlew test`
- `transaction-service`: `./gradlew test`
- `userdata-api`: `./gradlew test` and `./gradlew itest`

Node and web projects:

- `connector-service`: `npm test`
  - e2e: `npm run test:e2e`
- `admin-app`: no dedicated `test` script in `package.json`
  - use `npm run type-check`
  - use `npm run lint`
  - run Playwright directly when UI or flow coverage matters
- `web-app`: no dedicated `test` script in `package.json`
  - use `npm run lint`
  - use `npm run build` as the main validation step

Flutter:

- `mobile-app`: `flutter test`

## Lint And Validation Commands

- `connector-service`: `npm run check`
- `admin-app`: `npm run lint` and `npm run type-check`
- `web-app`: `npm run lint`
- `mobile-app`: `flutter analyze`

## Environment Hooks

No executable repo-level Claude hooks are committed yet.
Use these operational preflight checks instead:

1. Read root `AGENTS.md`, then the nearest local `AGENTS.md`.
2. Read `.vibe/GUARDS.md` before changing auth, payments, migrations, queues, webhooks, or integrations.
3. Confirm the owning service before editing cross-service flows.
4. Verify env/config assumptions from the local project files rather than copied notes.
5. Do not commit or expose secrets from local config, `.env`, `firebase_config.json`, or key material files.

Environment notes:

- Spring services require Java 17.
- Several Spring services resolve private the project packages from GitHub Packages using `GIT_USERNAME` and `GIT_TOKEN`.
- `web-app` declares Node `>=24` and npm `>=10`.
- `mobile-app` uses multiple environment files and Flutter entrypoints; preserve the existing environment split.

## GitNexus

Use GitNexus in this repo for:

- graph search
- blast radius analysis
- change detection

Primary reference:

- [`.claude/gitnexus.md`](</C:/Users/Lenovo/Documents/workspace/.claude/gitnexus.md>)

Recommended first-run command from repo root:

```bash
npx gitnexus analyze --skills --skip-agents-md --skip-embeddings
```

Project-scoped Codex MCP config is committed at:

- [`.codex/config.toml`](</C:/Users/Lenovo/Documents/workspace/.codex/config.toml>)
- [`.mcp.json`](</C:/Users/Lenovo/Documents/workspace/.mcp.json>) for Claude Code project-local MCP config

Use GitNexus to improve discovery and review quality, not to replace local standards or exact code inspection.

## Auth Boundary Reminders

- `authentication-api` is the primary auth authority.
- Treat JWT handling, OAuth flows, internal client credentials, route protection, and permission checks as high-risk.
- Do not broaden scopes or bypass local authorization checks for convenience.
- When a change affects auth assumptions in one service, inspect impacted consumers and clients before ship.
- For auth-adjacent work, verify behavior from code and local config, not from summaries alone.

## Reviewer Harness Preference

Follow `.claude/agents/rules/review-routing-rules.md`.

Preferred path:

1. if coding is in Claude Code, prefer Codex or Gemini CLI for review
2. if coding is in Codex, prefer Claude Code or Gemini CLI for review
3. if coding is in Gemini CLI, prefer Codex or Claude Code for review
4. if no second harness exists, use a separate reviewer sub-agent

High-risk areas should bias toward the strongest available independent reviewer path:

- auth and permissions
- payouts, refunds, balances, and transaction state
- migrations and backfills
- queues, Kafka, schedulers, and webhooks
- external provider contracts

When GitNexus is available, use it in review for:

- `detect_changes` on the full change set
- `impact` on key shared symbols when contract or flow risk is non-trivial

## Default Model Tier Mapping

- `junior`: Claude Haiku or GPT 5.4 with low reasoning
- `mid`: Claude Sonnet or GPT 5.4 with medium reasoning
- `lead`: Claude Opus or GPT 5.4 with very high reasoning
- `architect`: Claude Opus or GPT 5.4 with very high reasoning
- `reviewer`: Claude Opus or GPT 5.4 with very high reasoning
- `project-manager`: Claude Opus or GPT 5.4 with very high reasoning

Use `.claude/agents/rules/routing-rules.md` to decide when a task must be escalated from junior to mid, lead, or architect.

<<<END>>>

<<<FILE .mcp.json>>>
{
  "mcpServers": {
    "gitnexus": {
      "command": "gitnexus",
      "args": ["mcp"]
    }
  }
}

<<<END>>>

<<<FILE .claude/context/services/account-service.md>>>
# account-service

## 1. Purpose

`account-service` owns wallet and payment-instrument data for users and companies. It manages user wallets, bank accounts, SNCL cards, QR payout accounts, partner account mappings, and related admin/internal APIs.

## 2. Directory Structure

- `src/main/java/co/project/api/accounting/`
  - wallet, bankaccount, paymentinstrument, qrpayout, accountmanagement
- `src/main/java/co/project/api/v1/`
  - user, admin, and internal controllers
- `src/main/java/co/project/api/restclients/`
  - outbound calls to `userdata-api`, `transaction-service`, `connector-service`, `Zynk`
- `src/main/java/co/project/api/kafka/`
  - Kafka listeners, models, service
- `src/main/java/co/project/api/migrations/`
  - Mongock migrations
- `src/main/resources/`
  - `application*.properties`, `kafka.properties`, `db_scripts/`, i18n
- `script/`
  - ops/helper scripts

## 3. Main Entry Points

- `com.example.api.AccountServiceApplication`
- `com.example.api.config.AppConfig`
- Controllers:
  - user: `WalletController`, `BankManagementController`, `SNCLCardController`, `BeneficiaryController`
  - admin: `AdminWalletController`, `AdminBankManagementController`, `AdminPaymentInstrumentController`
  - internal: `WalletAccountInternalController`, `InternalPaymentInstrumentController`, `InternalPartnerAccountController`

## 4. Key Modules And Classes

- Wallets:
  - `WalletServiceImpl`, `WalletPendingBalanceServiceImpl`, `AdminWalletServiceImpl`
- Account and bank linking:
  - `AccountAddServiceImpl`, `AccountManagementServiceImpl`, `BankAccountServiceImpl`, `BankAccountValidationServiceImpl`, `MicroDepositAccountLinkServiceImpl`
- Payment instruments and company accounts:
  - `PaymentInstrumentServiceImpl`, `CompanyAccountManagementServiceImpl`
- SNCL:
  - `SNCLCardServiceImpl`, `SNCLStatementServiceImpl`, `SNCLActivityServiceImpl`
- External integrations:
  - `PlaidServiceImpl`, `NCHLServiceImpl`, `SilaServiceImpl`, `ZynkServiceImpl`
- Partner mapping:
  - `PartnerAccountEntityMappingServiceImpl`

## 5. Runtime Flow

Typical flow:

1. A user/admin/internal controller accepts a wallet, bank, or card request.
2. Service-layer validators check ownership, account state, partner support, and instrument rules.
3. The service reads or mutates Mongo entities for wallets, bank accounts, instruments, or partner mappings.
4. If cross-service coordination is needed, the service calls `userdata-api`, `transaction-service`, or `connector-service` through `restclients/`.
5. Kafka events are emitted or consumed for wallet creation, balance sync, bank verification, partner linking, and Plaid/Sila webhook processing.

## 6. Configs And Env Vars

Primary config files:

- `src/main/resources/application.properties`
- env variants: `application-dev.properties`, `application-stage.properties`, `application-prod.properties`
- `kafka.properties`

Recurring env vars:

- auth/internal OAuth:
  - `AUTH_SERVICE_BASE_URL`
  - `INTERNAL_CLIENT_ID`
  - `INTERNAL_CLIENT_SECRET`
- Mongo and Kafka:
  - `MONGO_URI`, `MONGO_DB`
  - `KAFKA_SERVER_URLS`, `KAFKA_SASL_JAAS_CONFIG`, `KAFKA_SECURITY_PROTOCOL`, `SASL_MECHANISM`, `CONSUMER_GROUP_ID`
- downstream services:
  - `USERDATA_SERVICE_BASE_URL`
  - `TRANSACTION_SERVICE_BASE_URL`
  - `XONNECTOR_SERVICE_BASE_URL`
- partner integrations:
  - `SILA_CLIENT_SECRET`
  - `PLAID_BASE_URL`, `PLAID_CLIENT_SECRET`
  - `ZYNK_BASE_URL`

## 7. External Integrations

- `authentication-api` for JWT issuer and internal OAuth
- `userdata-api` for user/account/profile data
- `transaction-service` for wallet/transaction coordination
- `connector-service` for some integration-backed workflows
- Plaid
- Sila
- NCHL
- Zynk
- Kafka

## 8. Tests

- No visible `src/test/java` suite is currently present in the repo root for this service.
- Validation depends heavily on service code, migrations, and manual/runtime integration behavior.
- There are manual DB scripts under `src/main/resources/db_scripts/`.

## 9. Risks And Gotchas

- Bank-linking, wallet-balance, and payment-instrument changes are high risk because they affect downstream payout and ledger behavior.
- Partner-linking flows span Kafka plus REST calls; partial failures can leave mappings half-created.
- `migrations/` and `db_scripts/` can mutate live financial/account data and need production-safe review.
- Config changes can silently break OAuth, Plaid, Sila, or Zynk calls because many URLs are property-driven.
- Internal and admin controllers are sensitive surfaces; scope/filter mistakes can expose privileged actions.

<<<END>>>

<<<FILE .claude/context/data-models/README.md>>>
# Data Models

These docs summarize the services in this monorepo that own persistent data.

Conventions:
- Focus is on root persisted collections/schemas, not every embedded helper POJO.
- Spring services mostly persist MongoDB documents with Spring Data annotations.
- `connector-service` persists MongoDB documents through NestJS Mongoose schemas.
- "Lifecycle rules" capture important state transitions, uniqueness guarantees, TTL behavior, and operational expectations.

Docs:
- [account-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/data-models/account-service.md)
- [authentication-api.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/data-models/authentication-api.md)
- [couponcode-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/data-models/couponcode-service.md)
- [notification-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/data-models/notification-service.md)
- [transaction-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/data-models/transaction-service.md)
- [userdata-api.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/data-models/userdata-api.md)
- [connector-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/data-models/connector-service.md)

High-value shared patterns:
- Many services use `AbstractEntity`/`BaseEntity` for ids plus created/updated/deleted metadata.
- Mongock migrations are used heavily in the Spring services.
- Financial and auth services depend on document-number sequences or unique compound indexes for correctness.
- `userdata-api` adds Mongo CSFLE encryption to PII-heavy collections.

<<<END>>>

<<<FILE .claude/context/data-models/account-service.md>>>
# account-service Data Models

Primary collections live under `/account-service/api/v1` but the persistence layer is MongoDB.

## Root Models

| Entity name | Fields | Relationships | Constraints | Indexes | Migrations | Lifecycle rules |
| --- | --- | --- | --- | --- | --- | --- |
| `PaymentInstrument` (`payment_instrument`) | `clientId`, `accountId`, `userId`, `addedBy`, `accountName`, `currency`, `linkedDate`, `instrumentType`, `paymentScope`, `accountProvider`, `linkMethod`, `accountStatus`, `userAccountType`, `accountVerificationDetails`, `primary`, `country` | Read-only reverse refs to `WalletAccount`, `BankAccount`, `SNCLCard`, `QRPayoutAccount` via lookup on `paymentInstrument` | Required: `clientId`, `accountName`, `currency`, `instrumentType`, `paymentScope`, `accountStatus` | No explicit collection-level index in the class; dependent models index the relationship back to it | Indirectly affected by migrations that add business accounts and reserves | Acts as the parent payment-instrument aggregate; linked child account/card documents are 1:1-ish by lookup and status is shared operationally |
| `BankAccount` (`bank_account`) | `clientId`, `accountId`, provider account ids, account/routing/mask, owner/bank metadata, `phoneNumber`, `country`, providers, `accountStatus`, provider metadata (`plaidMetaData`, `silaMetadata`, `nchlMetadata`), `remarks`, task history, `microDepositTimeline`, reminder flag | `paymentInstrument` is a lazy `DocumentReference` | `clientId` required; `paymentInstrument` required; several provider fields depend on link method | Indexed reference on `paymentInstrument` | `MigrateNchlBanks`, `AddDefaultBranch`, `AddSilaBusinessAccounts`, legacy account-migration flows | Holds verification and task history for linked bank accounts; micro-deposit lifecycle and sync/migration tasks are stored directly on the document |
| `WalletAccount` (`wallet_account`) | `clientId`, `accountId`, `userId`, `paymentInstrument`, `serviceProviderAccountId`, names, `accountStatus`, wallet providers, `silaMetadata`, `balance` | Unique lazy ref to `PaymentInstrument`; reverse lookup to many `WalletPendingBalance` rows | `clientId`, `paymentInstrument`, `serviceProviderAccountId`, `balance` required | Unique sparse index on `paymentInstrument`; unique index on `serviceProviderAccountId` | `AddSilaBusinessAccounts` and sequence/setup migrations influence provisioning | Represents a live stored-value wallet; pending balance rows reconcile in/outbound movements around the main balance |
| `WalletPendingBalance` (`wallet_pending_balance`) | `clientId`, `accountId`, `userId`, `walletAccount`, `amount`, `transactionId`, `status`, `submittedDate`, `reconcileDate`, `errorDate`, `cancelledDate` | Belongs to `WalletAccount` | Required: `clientId`, `accountId`, `walletAccount`, `amount`, `transactionId` | Non-unique index on `walletAccount`; unique index on `transactionId` | No dedicated migration found; participates in runtime reconciliation | State machine is implicit in dates plus `status`: `PENDING` to reconciled/error/cancelled |
| `SNCLCard` (`sncl_card`) | `clientId`, `accountId`, `userId`, `documentNumber`, `paymentInstrument`, transaction/refund ids, `cardStatus`, `statusTimeline`, balances, lock/expiry dates, speedup flags, exchange rate, beneficiary name, destination payment instrument ids | Unique ref to `PaymentInstrument`; read-only reverse refs to `SNCLStatement` and `SNCLActivity` | `clientId`, `accountId`, `userId`, `documentNumber`, `paymentInstrument` required | Unique index on `paymentInstrument`; sequence-backed document number | `InitializeSNCLCardDocumentNumberSequence`, `AddSnclCompanyCardReserve`, `AddSnclCompanyCardReserveIndia` | Card lifecycle is encoded in `cardStatus` + timeline; cards can lock, expire, refund, auto-convert, and accumulate statement/activity children |
| `SNCLActivity` (`sncl_activity`) | `clientId`, `accountId`, `userId`, `transactionId`, refs to instrument/card, transaction and post-balance amounts, `paymentScope`, `activity`, optional fee/exchange-rate snapshots | Belongs to both `PaymentInstrument` and `SNCLCard` | Required: ids, refs, amounts, `activity` | Compound index on `clientId`, `userId`, `accountId`, `paymentInstrument`, `createdDate`; separate indexes on instrument/card refs | No dedicated migration found | Append-only activity/audit trail for card events |
| `SNCLStatement` (`sncl_statement`) | statement period and card statement data, refs to `SNCLCard` and `PaymentInstrument` | Belongs to both card and payment instrument | Card/instrument refs required in practice | Indexed refs to card and payment instrument | No dedicated migration found | One statement record per card statement period/log event |
| `PartnerAccountMapping` (`partner_account_mappings`) | `clientId`, `accountId`, `userId`, `partnerEntityMappingId`, `payoutPartner`, `type`, `paymentInstrumentId`, `serviceProviderId` | Links account/payment instrument data to external partner identity/entity records | Required: most ids plus `payoutPartner`, `type`, `serviceProviderId` | Unique compound indexes on client+paymentInstrument+partner and partner-entity+partner+type; additional lookup compound index; separate index on `paymentInstrumentId` | No dedicated migration found | Used to remember external payout-partner account registration; uniqueness rules prevent duplicate mappings per partner/type |
| `Bank` / `BankDetails` (`banks`, `bank_details`) | `Bank`: `country`, `bankName`, `swiftCode`; `BankDetails`: `bank`, provider, `swiftCode`, `bankId`, `defaultBranchId`, capability flags | `Bank` reverse-loads many `BankDetails`; `BankDetails` points to `Bank` | No class-level bean constraints, but migration/runtime assumes valid provider metadata | No explicit indexes shown in these classes | `MigrateNchlBanks`, `AddDefaultBranch` populate and normalize Nepal bank metadata | Seed/reference data rather than user-owned state; downstream bank-linking depends on it staying stable |
| `NCHLBranch` (`nchl_branch`) | `bankId`, `branchId`, `branchName` | Logical child of NCHL bank metadata | None beyond runtime assumptions | Index on `bankId` | Fed by NCHL data population/update flows | Reference data for NCHL bank branching |

## Migration Notes

- Mongock scan package: `com.example.api.migrations`
- Main change units found:
  - `populate-banks-using-nchl`
  - `add-default-nchl-branch-id`
  - `add-sila-business-accounts`
  - `initialize-sncl-card-doc-no-sequence`
  - `add-sncl-company-reserve`
  - `initialize-plaid-bank-transfer-event-id-sequence`
  - `add-sncl-company-reserve-india`
- Legacy migration subsystem also persists:
  - `MigratingSenderAccount`
  - `MigratingBeneficiaryAccount`

## Gotchas

- `PaymentInstrument` is the aggregate hub, but the real business state often lives on the child documents.
- Uniqueness is enforced unevenly across models, so service logic matters as much as indexes.
- Card, wallet, and partner-account documents are financial-control data and should be changed with migration/backfill plans in mind.

<<<END>>>

<<<FILE .claude/context/api-catalogs/README.md>>>
# API Catalogs

These docs catalog the API-exposing backend services in this monorepo.

How to read them:
- Paths are shown relative to each service's configured base path.
- Spring services usually return `Result<T>` envelopes with one or more `errors` entries on failure.
- `connector-service` uses a Nest app with global prefix `api/v1` and returns `Result<T>`-style payloads via shared helpers.
- Unless a doc says otherwise, no explicit rate limiting was found in controller/config scans.

Catalogs:
- [backend-services.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/backend-services.md)
- [account-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/account-service.md)
- [authentication-api.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/authentication-api.md)
- [couponcode-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/couponcode-service.md)
- [notification-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/notification-service.md)
- [transaction-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/transaction-service.md)
- [userdata-api.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/userdata-api.md)
- [connector-service.md](/C:/Users/Lenovo/Documents/workspace/.claude/context/api-catalogs/connector-service.md)

Out of scope:
- `web-app`, `admin-app`, and `mobile-app` consume APIs but are not primary backend API providers here.

<<<END>>>

<<<FILE .claude/context/api-catalogs/account-service.md>>>
# account-service API Catalog

Base path: `/account-service/api/v1`

Auth pattern:
- User routes typically require `HAS_ACCOUNT_USER_SCOPE`
- Internal routes typically require `HAS_INTERNAL_SERVICE_SCOPE`
- Admin routes use `HAS_ACCOUNTS_ADMIN_READ_SCOPE` or `HAS_ACCOUNTS_ADMIN_WRITE_SCOPE`

## Endpoint Groups

| Method | Path | Auth requirements | Request shape | Response shape | Error behavior | Rate-limit or idempotency notes |
| --- | --- | --- | --- | --- | --- | --- |
| `GET` | `/accounts/wallet/payment-instrument/{paymentInstrumentId}` | account user scope | Path param `paymentInstrumentId`, query `country` | `Result<UserWalletAccountModel>` | Swagger annotations indicate `400`, `403`, `404`; missing wallet resolves to not-found result | No explicit rate limit or idempotency |
| `GET` | `/accounts/wallet/user/{userId}/user-account/{userAccountId}` | account user scope | Path params plus query `country` | `Result<List<UserWalletAccountModel>>` | Standard `Result` error envelope on validation or lookup failures | No explicit rate limit |
| `POST` | `/accounts/wallet/{id}/sync-balance` | account user scope | Path param `id` | `Result<UserWalletAccountModel>` | Sync failures surface as standard service/result errors | No explicit idempotency header found |
| `GET` | `/accounts/sncl-card`, `/accounts/sncl-card/summary`, `/accounts/sncl-card/payment-instrument/{paymentInstrumentId}` | account user scope | Query or path params by route | `Result<...SNCL card model...>` | Uses standard result/error handling | No explicit rate limit |
| `POST` | `/accounts/sncl-card/insights` | account user scope | JSON body for insights query | `Result<...insights model...>` | Validation and domain failures return result errors | No explicit idempotency |
| `POST` | `/beneficiary/bank/add-account` | account user scope | JSON body for beneficiary bank creation | `Result<...beneficiary/payment instrument model...>` | Swagger imports indicate `400`, `403`, `404`, `500` are expected | No explicit idempotency; financially sensitive |
| `PUT` | `/beneficiary/bank/...` | account user scope | JSON update body plus route params | `Result<...beneficiary model...>` | Standard validation and not-found handling | No explicit rate limit |
| `DELETE` | `/beneficiary/bank/payment-instrument/{id}` | account user scope | Path param `id` | `Result<Void>` or success response | Not-found and forbidden style errors expected | No explicit idempotency |
| `GET` | `/accounts/bank/...` | mixed user/internal scopes by endpoint | Query and path params for bank-account lookup | `Result<...bank account model/list...>` | Standard result envelope | No explicit rate limit |
| `POST` | `/plaid/...` | account user scope | Plaid request DTOs such as link/account sync payloads | `Result<...Plaid/account model...>` | Validation and downstream integration errors likely bubble as `400`/`500`-class results | No explicit idempotency; downstream Plaid effects |
| `POST` | `/wallet-pending-balance`, `/wallet-pending-balance/update-status` | internal service scope | Internal JSON DTOs for pending-balance create/update | `Result<...pending balance model...>` | Hidden/internal controllers use the same result envelope | Internal-only; no explicit idempotency |
| `POST` | `/internal/wallet-account/update-balance` | internal service scope | JSON balance update DTO | `Result<...wallet account model...>` | Standard result errors | Internal-only; write path |
| `POST` | `/sncl-card`, `/sncl-card/update-balance`, `/sncl-card/unlock/{instrumentId}`, `/sncl-card/cancel` | internal service scope | Internal card management DTOs | `Result<...SNCL card model...>` | Internal errors returned via result envelope | Internal-only; high side-effect surface |
| `POST` | `/plaid/sync/...`, `/nchl/...`, `/accounts/company/...`, admin wallet/card routes | admin scopes | Admin DTOs and filters | `Result<...>` | Admin routes rely on scope failures plus service validation | No explicit rate limit |

## Notes

- Local `application.properties` uses `/account/api/v1`, but shared/dev/prod configs use `/account-service/api/v1`; prefer the latter for repo-level docs.
- No repo-local HTTP rate limiter was found.
- The service is a heavy downstream caller of `userdata-api`, `transaction-service`, `connector-service`, Plaid, Sila, NCHL, and Zynk, so many `500`-class failures are likely integration-driven.

<<<END>>>

<<<FILE .claude/context/integrations/README.md>>>
# Integrations

Focused guides for the highest-risk external integration surfaces in this monorepo.

Use these docs when changing provider adapters, webhook handlers, queue consumers, analytics tracking, or cross-service event flows.

Recommended reading order:

- `payment-providers.md`
- `auth-providers.md`
- `queues-and-event-buses.md`
- `webhooks.md`
- `analytics-vendors.md`

These guides complement:

- `../repo-overview.md` for repo shape
- `../services/` for service-level architecture
- `../api-catalogs/` for endpoint details
- `../data-models/` for persisted entities and migrations

Treat these files as safety-focused references. They are intended to highlight risky change surfaces, common failure modes, and the files that usually need to move together.

<<<END>>>

<<<FILE .claude/context/integrations/payment-providers.md>>>
# Payment Providers

## How the Integration Works

This repo uses several payment and banking partners across multiple services rather than one shared payment gateway.

- `account-service` owns user-facing bank and wallet linking flows, including Plaid link-token creation and linked-account mutation through [`account-service/src/main/java/co/project/api/v1/PlaidController.java`](C:/Users/Lenovo/Documents/workspace/account-service/src/main/java/co/project/api/v1/PlaidController.java).
- `account-service` also contains partner-account registration logic for providers such as Zynk under `partneraccount/` and related `restclients/`.
- `transaction-service` owns payout orchestration and transaction state changes. For Muthoot, it delegates outward through connector-service via [`transaction-service/src/main/java/co/project/api/payout/muthoot/service/impl/XonnectorMuthootPayoutStrategyImpl.java`](C:/Users/Lenovo/Documents/workspace/transaction-service/src/main/java/co/project/api/payout/muthoot/service/impl/XonnectorMuthootPayoutStrategyImpl.java).
- `transaction-service` also contains NCHL and Sila payout or status-sync paths, plus webhook-driven status updates.
- `userdata-api` participates in provider-backed onboarding and KYC flows, especially for Sila and Zynk.
- `connector-service` is the main integration boundary for partner-specific payment protocols. Muthoot is implemented there via [`connector-service/src/payment/services/muthoot-payment.service.ts`](C:/Users/Lenovo/Documents/workspace/connector-service/src/payment/services/muthoot-payment.service.ts), SOAP client adapters, persistence, and BullMQ follow-up jobs.

The common pattern is:

1. A service accepts a domain request or emits an event.
2. Provider-specific DTOs and clients translate it into the partner contract.
3. Status is persisted locally.
4. Follow-up state arrives through polling, queues, or webhooks.
5. Final state is propagated back into domain models and Kafka events.

## How to Extend It Safely

- Keep provider-specific request and response mapping isolated. Do not reuse one provider DTO for another provider just because the fields look similar.
- Preserve idempotency boundaries around payout creation, refund creation, and status synchronization. Financial side effects must be safe under retries.
- Treat provider status mapping as business logic, not plumbing. Any new status or error code should be mapped explicitly and reviewed for downstream FSM impact.
- Add new provider fields as additive changes first where possible, especially for payloads persisted or reprocessed later.
- If a provider callback, queue job, and polling flow can all update the same transaction, document the source-of-truth precedence before changing the code.
- Avoid editing only the outward client call. Payment integrations usually require matching changes to persistence, event publication, status sync, and API responses.

## Files Typically Touched

- `account-service/src/main/java/co/project/api/v1/PlaidController.java`
- `account-service/src/main/java/co/project/api/partneraccount/`
- `account-service/src/main/java/co/project/api/restclients/`
- `transaction-service/src/main/java/co/project/api/payout/`
- `transaction-service/src/main/java/co/project/api/transaction/fsm/`
- `transaction-service/src/main/java/co/project/api/restclients/`
- `transaction-service/src/main/java/co/project/api/webhooks/`
- `userdata-api/src/main/java/co/project/api/webhooks/`
- `userdata-api/src/main/java/co/project/api/restclients/`
- `connector-service/src/payment/`
- `connector-service/src/refund/`
- `connector-service/src/report/`
- `connector-service/src/settled-session/`
- `connector-service/src/kafka/`
- service `application*.properties`, `kafka.properties`, and provider-specific config classes

## Tests Required

- Provider client unit tests for request mapping, status parsing, and error handling
- Service-level tests for duplicate-request protection and retry safety
- State-transition tests when provider status changes can move a transaction or payout FSM
- Webhook or polling tests for out-of-order status updates
- Queue tests when a provider uses delayed follow-up checks
- Contract-style tests for any new serialized payloads or callback bodies

Existing examples worth following:

- [`connector-service/test/unit/payment/muthoot-payment.service.spec.ts`](C:/Users/Lenovo/Documents/workspace/connector-service/test/unit/payment/muthoot-payment.service.spec.ts)
- [`connector-service/test/unit/payment/muthoot-soap-client.service.spec.ts`](C:/Users/Lenovo/Documents/workspace/connector-service/test/unit/payment/muthoot-soap-client.service.spec.ts)

## Common Failure Modes

- Duplicate payout or refund submission during retries
- Incorrect provider-status mapping that finalizes a transaction too early or too late
- Polling and webhook handlers racing each other and overwriting a newer status
- Silent drift between provider DTOs and local persistence models
- Timeout handling that marks a request failed when the provider later completes it
- Missing idempotency or correlation keys across service boundaries
- Partner credential or endpoint mismatches between environments

<<<END>>>

<<<FILE .claude/context/repomix/README.md>>>
# Repomix Artifacts

These files are generated discovery artifacts for the this monorepo.

## Scan Strategy

Repomix is used here in two layers:

- `repo-index.md`
  - repo-wide structural scan
  - generated with `--no-files` so it stays lightweight
  - used to understand top-level projects, major folders, and overall shape
- `services/*.md`
  - one focused pack per major deployable unit
  - generated with `--compress` so the output emphasizes structure, code, and config instead of raw volume

## Directories Scanned

Repo-wide scan:

- repository root for structure only

Per-service scans:

- `account-service`
- `authentication-api`
- `couponcode-service`
- `notification-service`
- `transaction-service`
- `userdata-api`
- `connector-service`
- `admin-app`
- `web-app`
- `mobile-app`

## What Each Service Pack Includes

Spring services:

- `src/main/**`
- `src/test/**`
- `src/integrationTest/**` where present
- `build.gradle`, `settings.gradle`
- `Dockerfile`, `docker-compose*`
- `README.md`, `AGENTS.md`
- `script/**`
- `.github/**`

`connector-service`:

- `src/**`
- `test/**`
- `package.json`, `package-lock.json`
- `tsconfig*.json`
- `Dockerfile`, `docker-compose*`
- `README.md`, `AGENTS.md`, `CLAUDE.md`
- `.github/**`

`admin-app`:

- `src/**`
- `tests/**`
- `package.json`, `package-lock.json`
- `tsconfig*.json`
- `vite.config.*`, `playwright.config.*`
- `README.md`, `AGENTS.md`, `CLAUDE.md`
- `.vibe/**`, `.claude/**`, `.github/**`

`web-app`:

- `src/**`
- `Docs/**`
- `package.json`, `package-lock.json`
- `tsconfig*.json`
- `next.config.*`
- `README.md`, `AGENTS.md`, `CLAUDE.md`
- `.github/**`

`mobile-app`:

- `lib/**`
- `test/**`
- `packages/design_system/**`
- `pubspec.yaml`
- `README.md`, `AGENTS.md`
- `docs/**`
- `.github/**`

## What Is Deliberately Excluded

The generated packs intentionally exclude high-noise or sensitive material where possible:

- `.git/**`, `.context/**`
- `node_modules/**`, `dist/**`, `build/**`, `.next/**`, `.dart_tool/**`, `coverage/**`, `target/**`
- `.env*`
- known secret-bearing files such as `firebase_config.json` and `master-key.txt`
- bulky resource/data folders where they are not useful for doc writing
- selected frontend asset-heavy paths to avoid oversized packs

Some source files may still reference assets or generated folders in code or config. That is expected.

## How These Artifacts Should Be Used

Use these generated files as discovery inputs for the human-written docs under `.context/`:

- `repomix/repo-index.md`
  - primary source for `repo-overview.md`
  - useful for validating repository classification, top-level boundaries, and cross-project navigation
- `repomix/services/*.md`
  - primary source for `.context/services/*.md`
  - useful for summarizing module layout, major entry points, config patterns, tests, and deployment files

Secondary downstream uses:

- API docs:
  - service packs help populate `.context/api-catalogs/*.md`
  - especially by locating controllers, route modules, DTOs, and client layers
- Data-model docs:
  - service packs help populate `.context/data-models/*.md`
  - especially by locating entities, schemas, migrations, DB scripts, and shared domain types

## Human-Readable Docs vs Generated Packs

Repomix output is a discovery artifact, not the final documentation.

Use it to:

- narrow where to read next
- bootstrap summaries faster
- cross-check conventions across services

Do not treat it as a replacement for:

- the source code
- local project docs
- service-level `.context/` notes
- final hand-written summaries in this root `.context/`

<<<END>>>

<<<FILE .claude/context/builds/INDEX.md>>>
# Builds Index

All builds discoverable here. Grep by slug or service to find related prior work.

| Slug | Version | Status | Date | Branch | PRs |
|------|---------|--------|------|--------|-----|
| receiver-tracking | v1 | shipped | 2026-06-06 | GSB2-115-receiver-tracking | transaction-service#758, notification-service#181 (meta not PR'd) |
| receiver-account-claim | v1 | shipped | 2026-06-08 | GSB2-127 | userdata-api#676, authentication-api#245 (meta not PR'd) |
| ledger-event-contract-sync | v1 | shipped | 2026-06-08 | hotfix/ledger-event-contract-sync | connector-service#70 (meta not PR'd) |
| signup-promotion-create-coupons | v1 | init | 2026-06-17 | feature/signup-promotion-create-coupons | — |

<<<END>>>

---

# Part 4 — Reconstruction

## Option A — Tell the agent

Paste this file into the new repo and instruct:

> "For every `<<<FILE path>>> … <<<END>>>` block in AGENTIC-BOOTSTRAP.md, create the file at `path` with the exact content between the markers. Apply Part 2 verbatim. For Part 3, keep the file structure but replace the project service names, commands, and paths with this repo's own. Then create the empty directories listed in Part 3. Finally adapt root `AGENTS.md`'s service inventory and `.claude/project-config.md` commands to this repo."

## Option B — Run the extractor

Save this file as `AGENTIC-BOOTSTRAP.md` at the repo root and run:

```bash
python3 - "$PWD/AGENTIC-BOOTSTRAP.md" <<'PY'
import os, sys, re
src = sys.argv[1]
with open(src, encoding="utf-8") as fh:
    lines = fh.readlines()
path = None
buf = []
written = 0
for ln in lines:
    m = re.match(r'^<<<FILE (.+)>>>\s*$', ln)
    if m:
        path = m.group(1).strip()
        buf = []
        continue
    if ln.rstrip("\n") == "<<<END>>>" and path is not None:
        os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
        content = "".join(buf)
        # the bundler prepended one "\n" before <<<END>>>; strip exactly one to be lossless
        if content.endswith("\n"):
            content = content[:-1]
        with open(path, "w", encoding="utf-8") as out:
            out.write(content)
        written += 1
        path = None
        continue
    if path is not None:
        buf.append(ln)
print(f"reconstructed {written} files")
PY
chmod +x .claude/statusline.sh 2>/dev/null || true
mkdir -p .claude/context/{services,api-catalogs,data-models,integrations,repomix/services,builds} .vibe/builds bugs
echo "done. Now adapt AGENTS.md + .claude/project-config.md to this repo."
```

After extraction:

1. Edit root `AGENTS.md` — replace the service inventory and command list with the new repo's services/commands.
2. Edit `.claude/project-config.md` — set this repo's build/test/lint commands, auth boundaries, model-tier mapping.
3. Regenerate `.claude/context/**` for the real services (repomix + GitNexus, then write docs).
4. Confirm `.claude/settings.json` plugins/statusline and `.claude/settings.local.json` permissions fit the new environment.
5. Run `/bug-ledger-init` to scaffold `bugs/`, and `/build-help` to confirm the pipeline is wired.

---

*Generated from the `agentic-meta` meta-repo. Part 2 = portable framework (verbatim). Part 3 = project-specific (adapt). The `.claude/context/**` content and `.vibe/builds/**` history are intentionally excluded — regenerate them per repo.*
