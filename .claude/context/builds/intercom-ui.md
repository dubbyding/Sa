# Build: intercom-ui

- **Slug:** intercom-ui
- **Current version:** v1
- **Branch:** feature/intercom-ui (off feature/ble-mesh-intercom)
- **Ticket:** none
- **Init:** 2026-06-20
- **Design skill:** ui-ux-pro-max
- **Impl target:** Android Jetpack Compose (Kotlin)

## Raw requirement

Design + build the Jetpack Compose UI for the BLE mesh intercom. Surfaces: permission/onboarding, push-to-talk (PTT), channel picker (group/private), peer + connection/signal status list, pairing/bonding flow, foreground-service running state. Visual + interaction design driven by `ui-ux-pro-max`. Backend under `com.rajmaharjan` (ble, connection, routing, channel, security, audio, serialization) already exists — UI wires to those seams, no protocol changes.

## Notes

- Backend branch `feature/ble-mesh-intercom` carries all mesh/protocol/security work this UI consumes.
- Existing UI surface is minimal: `MainActivity` (permission request + start/stop service) + foreground-service notification. Everything else is net-new.
