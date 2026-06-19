# app — Sā BLE mesh intercom

## 1. Purpose

`app` is the single Android (Kotlin) module that builds **Sā**, a Bluetooth Low
Energy mesh audio intercom for groups of riders. Phones form a self-healing BLE mesh
and relay compressed voice between earpieces. Full design: [`plan.md`](../../../plan.md).

## 2. Directory Structure

- `app/src/main/java/com/rajmaharjan/`
  - `ble/` — BLE Communication Layer (`BluetoothAdapter` / `BluetoothGatt`)
  - `connection/` — Connection Manager (peers, RSSI, auto-reconnect)
  - `routing/` — Routing Engine (distance-vector tables, announcements, TTL)
  - `channel/` — Channel Manager (subscriptions, play vs relay)
  - `security/` — Security Layer (keypair, key exchange, sign/verify)
  - `audio/` — Audio Handler (capture, compression, playback)
  - `serialization/` — binary encode/decode for all message types
  - `MainActivity.kt` — app entry point (UI shell)
- `app/src/main/res/` — Android resources (layouts, values, manifest assets)
- `app/src/main/AndroidManifest.xml` — permissions and component declarations
- `app/src/test/` — JVM unit tests
- `app/src/androidTest/` — instrumented tests

## 3. Layer Responsibilities

See [root `AGENTS.md`](../../../AGENTS.md) "Architecture Layers". Each layer owns a
boundary; behavior stays in the layer that owns it.

## 4. High-Risk Areas

- **security** — keypair generation, key storage, packet signing/verification, the
  pairing handshake. Relays must pass signatures through untouched.
- **routing** — TTL handling, loop prevention, route expiry; correctness bugs here
  silently break delivery.
- **serialization** — the binary wire format is a shared contract across all layers.
- **ble** — connection lifecycle, reconnection, and Android runtime permissions.
- **audio** — real-time capture/playback and microphone permission handling.

## 5. Commands

From the repo root (see [`.claude/project-config.md`](../../project-config.md)):

- build: `./gradlew :app:assembleDebug`
- unit tests: `./gradlew :app:testDebugUnitTest`
- lint: `./gradlew :app:lintDebug`
