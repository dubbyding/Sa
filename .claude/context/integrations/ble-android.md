# BLE + Android Platform Integration

## How the Integration Works

Sā has no remote backend. It integrates with the Android platform and Bluetooth
hardware. The high-risk surfaces are BLE connection lifecycle, runtime permissions,
and real-time audio.

- **BLE Communication Layer** (`ble`) wraps `BluetoothAdapter` / `BluetoothGatt`:
  scanning/advertising, GATT connect/disconnect, and raw byte transfer. This is where
  Android version differences and connection edge cases concentrate.
- **Connection Manager** (`connection`) tracks connected peers, RSSI, and drives
  auto-reconnect to known/paired devices.
- **Audio Handler** (`audio`) captures the microphone, compresses to a low-bitrate
  codec for BLE, and plays received audio — subject to the `RECORD_AUDIO` permission
  and real-time latency constraints.

## Required Android Permissions

Declared in `app/src/main/AndroidManifest.xml`; the BLE-scan/connect ones are runtime
permissions on Android 12+ (API 31):

- `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` (API 31+)
- `ACCESS_FINE_LOCATION` (required for BLE scanning on API < 31)
- legacy `BLUETOOTH`, `BLUETOOTH_ADMIN` (maxSdk 30)
- `RECORD_AUDIO` for microphone capture

## Common Failure Modes

- Missing runtime permission → scan/connect silently returns nothing; always check
  grants before BLE calls on API 31+.
- GATT callbacks arrive on a binder thread; do not block them.
- Reconnect storms when a peer flaps in/out of range — back off and dedupe.
- Audio underruns/overruns if capture and playback buffers are mismatched.

## Files That Usually Move Together

- `ble/` connection code + `AndroidManifest.xml` permissions + the runtime-permission
  request flow in the UI.
- `audio/` capture/playback + `RECORD_AUDIO` permission handling.
