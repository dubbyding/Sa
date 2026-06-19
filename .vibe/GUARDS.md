# GUARDS

These are repository-level safety guards for this single-module Android app.

This is one git repository containing one Android application module (`app`, Kotlin), layered by package under `com.rajmaharjan`: `ble`, `connection`, `routing`, `channel`, `security`, `audio`, `serialization`.
Guards must therefore protect not only local code correctness, but also:

- layer ownership
- cross-cutting and protocol contracts
- async/protocol schema stability
- rollout and compatibility safety

If a change violates one of these guards, pause and escalate rather than pushing through with a local fix.

## Auth And Permissions

- Do not weaken auth, crypto, or permission checks for convenience.
- Do not broaden scopes, Android permissions, access boundaries, or trust rules without explicit review.
- Do not move auth or crypto logic into the wrong layer.
  - The `security` layer remains the auth/crypto authority.
- Do not assume an upstream caller already enforced identity, ownership, pairing, or scope.
  - Re-check at the correct local boundary.
- Any change to:
  - key handling and crypto
  - pairing and trust establishment
  - Android runtime permission gating
  - protected behavior in the `security` layer
  - permission evaluation
  must be treated as high-risk and reviewed accordingly.

## Data Integrity

- Do not change the owner of a piece of data casually.
- Do not bypass the layer that owns a record just because another layer can reach the store or a side effect more easily.
- Do not write partial updates that can leave security, connection, or channel state inconsistent.
- When updating state that is read by other layers, preserve existing invariants until all contract consumers are updated.
- Persistence migrations and backfills must be append-only in intent and reversible in operational planning where possible.
- If correctness depends on order, uniqueness, or id generation, do not change that behavior without explicit validation and review.

## Idempotency

- Any operation that can be retried, replayed, or received more than once must be safe to execute more than once.
- Treat these flows as idempotency-sensitive by default:
  - BLE message delivery
  - routing retransmission
  - channel message replay
  - background/foreground service jobs
  - scheduled jobs
- Do not add side effects before dedupe, correlation, or final-state checks are in place.
- If a flow already has an idempotency or correlation key (for example a message id or sequence number), preserve it.
- If a flow lacks a clear dedupe boundary and introduces irreversible state, escalate before proceeding.

## External Contracts

- Do not change serialization or protocol message mapping casually.
- Keep protocol-specific message shapes and adapters isolated.
- Do not reuse one protocol message shape for another just because fields look similar.
- Any change to:
  - serialization message shape
  - protocol payload handling
  - channel/routing status mapping
  - configuration contract
  - interface expected by other layers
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
- Do not treat a timeout as proof of failure in BLE or routing workflows where eventual completion is possible.
- Retransmission, callbacks, and background jobs that touch the same state must have a clear source-of-truth precedence.
- Do not inherit scheduler or executor defaults silently when security- or connection-sensitive side effects are involved.
- If retry behavior can produce duplicates, review idempotency before shipping.

## Observability And Failure Handling

- Do not swallow failures in security, BLE connection/pairing, routing, channel state, migrations, or background services.
- Failures must be:
  - logged with enough context to investigate
  - classified as expected, retriable, or terminal where possible
  - visible through existing logs or metrics surfaces
- Log identifiers, not secrets.
  - Prefer message ids, sequence numbers, connection ids, or device identifiers.
- Do not log raw secrets, keys, full crypto material, or unnecessary full protocol payloads.
- If a failure is intentionally ignored, say so explicitly in code or logs.

## Privacy And Secret Handling

- Never commit or expose secrets, private keys, tokens, or raw credential material.
- Never log raw PII, key material, or sensitive identity data.
- Do not move sensitive data into analytics, logs, error messages, or caches unless the system is explicitly designed for it.
- Treat the persistence and security layers as privacy-critical by default.
- When handling config, use environment-backed or existing secure patterns.
  - Do not introduce new secret-loading conventions casually.

## Cross-cutting Contracts

- In this app, layer boundaries are real.
- If a task changes a contract surface, identify every impacted layer or area before implementation proceeds.
- Cross-cutting changes are required when a task changes:
  - serialization message shape
  - routing/channel payloads
  - protocol semantics
  - auth/permission scope assumptions
  - configuration contract assumptions
  - schema or migration sequencing that other layers rely on
- Do not let one layer become the accidental undocumented owner of another layer's contract.
- Contract owners should remain explicit.

## Async/Protocol Stability

- BLE, routing, channel, and async payload changes must be compatibility-aware.
- Prefer additive payload evolution.
- Do not remove or rename fields that consumers may still rely on without a staged migration plan.
- Validate async/protocol payloads before side effects.
- Keep consumer code resilient to duplicate delivery, delayed delivery, and out-of-order delivery where the platform already exhibits those risks.
- If an async message can trigger security changes or irreversible actions, require stronger tests and review before release.

## Practical Escalation Triggers

Escalate immediately if a change:

- weakens auth, crypto, or permission boundaries
- affects security, pairing, routing, or channel state transitions
- changes persistence schema or migration behavior
- changes serialization, protocol, or channel/routing contracts
- introduces new retries, new async side effects, or new duplicate-delivery risk
- changes privacy posture or secret-handling behavior
- crosses layer ownership boundaries without a clear owner

## Ship Rule

Do not ship a change that fails one of these guards just because:

- the diff is small
- the local tests pass
- the code is “cleaner”
- the shortcut is temporary

In this app, small diffs can still have large cross-cutting or security impact.
