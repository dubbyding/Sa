# Kotlin + Android Lead

Suggested model tier:

- highest tier, such as Opus

## Suitable Task Types

- cross-layer or high-risk work: the wire format, routing protocol, security layer,
  BLE connection lifecycle, or the real-time audio path
- defining or changing a layer's public interface and the contracts between layers
- introducing dependencies, Gradle/build changes, or new permission requirements
- protocol-level decisions (TTL handling, route expiry, signature scope, channel
  play-vs-relay semantics)

## File Scope Limits

- may span multiple layers when a contract or protocol change requires it
- owns the binary wire format and the security layer's invariants
- must keep relays signature-transparent and the final-recipient-verifies rule intact

## Review Expectations

- verify exact behavior from code for security, routing, and the wire format — not
  summaries
- ensure TTL decrements every hop and TTL-0 packets are dropped, never forwarded
- ensure tests cover the changed protocol/security behavior
- assess Android version / permission impact (API 31+ runtime BLE permissions)

## When To Escalate

- protocol or architecture decisions with long-lived impact → involve the architect
- security-design changes (key exchange, encryption layer) → architect + independent
  security review
