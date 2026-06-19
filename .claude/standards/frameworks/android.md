# Android Standard

Conventions for the Android app module (`app`). Pairs with the Kotlin language
standard ([`../languages/kotlin.md`](../languages/kotlin.md)).

## Project Shape

- Single application module `app`, Gradle Kotlin DSL, version catalog at
  `gradle/libs.versions.toml`.
- `namespace` / `applicationId`: `com.rajmaharjan`. `minSdk = 26`, `compileSdk`/
  `targetSdk = 34`. JVM target 17.
- Source layered by package under `com.rajmaharjan`: `ble`, `connection`, `routing`,
  `channel`, `security`, `audio`, `serialization`. Keep behavior in its owning layer.

## Manifest & Permissions

- BLE on API 31+ uses runtime permissions: `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`,
  `BLUETOOTH_CONNECT`. Always check grants before BLE calls.
- `ACCESS_FINE_LOCATION` only for BLE scanning on API < 31 (`maxSdkVersion="30"`).
- `RECORD_AUDIO` for microphone capture — request at runtime before capture.
- Declare `android.hardware.bluetooth_le` as required.

## Lifecycle & Threading

- GATT callbacks arrive on binder threads; never block them — post to a coroutine
  dispatcher.
- Tie connection/audio scopes to a lifecycle owner; tear down on stop.
- Handle reconnect storms with backoff and dedupe (peers flapping in/out of range).

## UI

- Keep the UI a thin shell over the layers; no mesh logic in Activities/Fragments.
- Expose layer state to UI via `Flow`/`StateFlow`, observed in a lifecycle scope.

## Build & Verify

- build: `./gradlew :app:assembleDebug`
- unit tests: `./gradlew :app:testDebugUnitTest`
- lint: `./gradlew :app:lintDebug`
- instrumented tests (device/emulator): `./gradlew :app:connectedDebugAndroidTest`

## High-Risk Areas

Verify exact behavior from code, not summaries: the `security` layer (keypair,
sign/verify, pairing handshake), routing correctness (TTL/loops/expiry), the binary
wire format in `serialization`, BLE lifecycle, and the real-time audio path.
