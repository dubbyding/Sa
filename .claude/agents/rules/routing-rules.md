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

