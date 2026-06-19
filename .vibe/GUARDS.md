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

