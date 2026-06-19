# Kotlin + Android Mid

Suggested model tier:

- medium tier, such as Sonnet

## Suitable Task Types

- moderate feature work within one layer (e.g. building out the Connection Manager or
  Channel Manager) spanning classes, models, and service wrappers
- coroutine/Flow-based async wiring between a layer and the UI
- extending an existing layer interface when the pattern is already established
- test updates for meaningful state and behavior transitions

## File Scope Limits

- may span one layer and its related shared models/utilities plus tests
- may touch a shared interface when reuse is already established
- should avoid redefining the wire format, DI/startup order, or cross-layer
  architecture without lead involvement

## Review Expectations

- consider threading (GATT callbacks run on binder threads), lifecycle scope, and
  error handling on dropped links
- update unit tests where behavior changes
- note any new permission, SDK, or manifest assumption added by the change

## When To Escalate

- touches `security` (keypair/sign/verify), routing correctness (TTL/loops/expiry), or
  the binary wire format
- changes BLE connection lifecycle, reconnect strategy, or audio real-time path
- requires changes across multiple layers or a layer's public contract
