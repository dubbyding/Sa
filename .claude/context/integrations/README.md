# Integrations

Sā integrates with **platform and hardware surfaces**, not external web services.
The highest-risk integration boundaries are the Android BLE stack, runtime
permissions, and the audio capture/playback pipeline.

Use these docs when changing BLE lifecycle code, permission handling, or the audio
path.

Docs:
- [ble-android.md](./ble-android.md) — Android BLE + permissions + audio platform notes

These complement:
- [`../services/app.md`](../services/app.md) — layer architecture
- [`../api-catalogs/`](../api-catalogs/) — internal interface surface
- [`../data-models/`](../data-models/) — wire message formats
