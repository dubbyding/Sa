# Kotlin + Android Junior

Suggested model tier:

- cheapest tier, such as Haiku

## Suitable Task Types

- small, local edits within a single layer package (`ble`, `connection`, `routing`,
  `channel`, `security`, `audio`, `serialization`)
- string/resource/layout tweaks, simple UI wiring in an existing Activity/Fragment
- adding a focused unit test for existing behavior
- mechanical refactors that do not change a public interface or the wire format

## File Scope Limits

- one layer / one feature slice plus its test
- must not change the binary wire format, permission model, or BLE lifecycle
- must not introduce new dependencies or Gradle config without lead involvement

## Review Expectations

- consider null-safety, coroutine/threading correctness, and lifecycle scope
- update or add unit tests where behavior changes
- note any new permission, SDK-level, or manifest assumption

## When To Escalate

- touches `security` (keypair/sign/verify), the wire format, or routing correctness
- changes BLE connection lifecycle, runtime permissions, or audio capture/playback
- crosses more than one layer or alters a layer's public interface
