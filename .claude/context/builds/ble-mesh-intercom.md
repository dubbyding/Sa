# Build: ble-mesh-intercom

- **Slug:** ble-mesh-intercom
- **Current version:** v1
- **Branch:** feature/ble-mesh-intercom
- **Ticket:** (none)
- **Init timestamp:** 2026-06-19
- **Raw requirement source:** `plan.md` — Bluetooth Mesh Audio Intercom design document

## Raw Requirement (summary)

Android (Kotlin) BLE mesh network for group voice intercom (riders). Self-healing
distance-vector routing, per-device keypair signing, channel-based play/relay,
auto-reconnect, compact binary serialization. Seven layers: ble, connection,
routing, channel, security, audio, serialization.

See `plan.md` at repo root for the full design document.
