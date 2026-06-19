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

