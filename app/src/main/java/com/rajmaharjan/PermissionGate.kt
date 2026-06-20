package com.rajmaharjan

import android.Manifest
import android.os.Build

/**
 * Runtime permission gate (T10) — the single, fail-closed decision point for whether the
 * app currently holds the grants required **before** a BLE or microphone call (GUARDS
 * Auth/Permissions: never weaken permission checks; always check before BLE calls).
 *
 * ## Why a gate, and why fail-closed
 *
 * On API 31+ BLE scanning/advertising/connecting and on every API microphone capture are
 * runtime-permission gated. The [AndroidBleTransport][com.rajmaharjan.ble.AndroidBleTransport]
 * is annotated `@SuppressLint("MissingPermission")` because the permission check is the
 * **caller's** contract, not the transport's. This gate is that caller-side contract: wiring
 * must consult it before starting scan/advertise/connect/bond ([hasBlePermissions]) and before
 * starting capture ([hasAudioPermission]). All required permissions in a group must be granted
 * for the predicate to be `true` — a single missing grant fails the whole group (never weaken:
 * partial grants are treated as ungranted for the operations that need the missing one).
 *
 * ## SDK-aware BLE permission set (R3 fix)
 *
 * The runtime permission BLE scanning actually requires depends on the OS version, and this gate
 * (`minSdk 26`) must reflect that or it fails **open** on older devices:
 *
 * - **API 31+ (`SDK_INT >= 31`):** the dedicated `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` /
 *   `BLUETOOTH_ADVERTISE` runtime permissions.
 * - **API < 31 (`SDK_INT < 31`):** BLE scan results are location-sensitive, so the platform
 *   requires **`ACCESS_FINE_LOCATION`** at runtime (the manifest declares it
 *   `maxSdkVersion="30"`); the `BLUETOOTH_SCAN/CONNECT/ADVERTISE` permissions do not yet exist.
 *   Omitting `ACCESS_FINE_LOCATION` here is exactly the original MEDIUM finding:
 *   [hasBlePermissions] could return `true` while a real scan fails for lack of location.
 *
 * The version branch is computed from the injected [sdkInt] (default
 * [Build.VERSION.SDK_INT]) so it is fully JVM-unit-testable off-device.
 *
 * ## Testable without a real `Context`
 *
 * The Android way to check a grant is
 * `ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED`.
 * Rather than depend on a `Context` (untestable on the JVM), this gate takes an injected
 * **permission checker** — `(String) -> Boolean` that returns `true` iff the named permission
 * is granted, exactly mirroring that `== PERMISSION_GRANTED` semantics. Production wiring
 * passes a checker backed by `ContextCompat.checkSelfPermission`; unit tests pass a fake set
 * of granted permissions. The gate itself holds **no** Android `Context` and is fully
 * JVM-unit-testable.
 *
 * @property isGranted returns `true` iff the given Android permission string is currently
 *   granted to this app. Production: `{ perm -> ContextCompat.checkSelfPermission(ctx, perm) ==
 *   PackageManager.PERMISSION_GRANTED }`.
 * @property sdkInt the running OS API level used to select the SDK-aware required-BLE set.
 *   Defaults to [Build.VERSION.SDK_INT]; injected explicitly by unit tests to exercise both
 *   the API<31 and API≥31 branches off-device.
 */
class PermissionGate(
    private val isGranted: (String) -> Boolean,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
) {

    /**
     * The runtime BLE permissions required on *this* device, selected by [sdkInt]:
     * [BLE_PERMISSIONS_API_31] on API 31+, otherwise [BLE_PERMISSIONS_LEGACY] (which includes
     * `ACCESS_FINE_LOCATION` — the grant BLE scan needs on API < 31). Pinned order; all must be
     * granted for [hasBlePermissions].
     */
    val requiredBlePermissions: List<String> =
        if (sdkInt >= Build.VERSION_CODES.S) BLE_PERMISSIONS_API_31 else BLE_PERMISSIONS_LEGACY

    /**
     * Every runtime permission the mesh needs to fully operate on *this* device (the SDK-aware
     * BLE set + audio), in declared order. Used by [missingPermissions] /
     * [hasAllRequiredPermissions].
     */
    val requiredPermissions: List<String> = requiredBlePermissions + AUDIO_PERMISSIONS

    /**
     * `true` iff **every** BLE runtime permission required on this device
     * ([requiredBlePermissions]) is granted. Must be `true` before any scan / advertise /
     * connect / bond call. Fail-closed: one missing grant → `false`. On API < 31 this includes
     * `ACCESS_FINE_LOCATION`; on API 31+ it is the `BLUETOOTH_SCAN/CONNECT/ADVERTISE` set.
     */
    fun hasBlePermissions(): Boolean = requiredBlePermissions.all(isGranted)

    /**
     * `true` iff [RECORD_AUDIO][Manifest.permission.RECORD_AUDIO] is granted. Must be `true`
     * before microphone capture. Independent of the BLE grants.
     */
    fun hasAudioPermission(): Boolean = isGranted(Manifest.permission.RECORD_AUDIO)

    /**
     * `true` iff **all** permissions the running mesh needs are granted — every required BLE
     * permission **and** audio. Convenience for the full start path (scan/connect + capture).
     * Fail-closed.
     */
    fun hasAllRequiredPermissions(): Boolean = hasBlePermissions() && hasAudioPermission()

    /**
     * The required permissions ([requiredPermissions]) that are **not** currently granted, in
     * declared order. Empty iff [hasAllRequiredPermissions] is `true`. Suitable to hand to a
     * runtime permission request. Never logs values; the strings are public Android constants.
     */
    fun missingPermissions(): List<String> = requiredPermissions.filterNot(isGranted)

    companion object {
        /**
         * Runtime BLE permissions required before scan/advertise/connect/bond on **API 31+**.
         * Pinned order; all must be granted for [hasBlePermissions] on those versions.
         */
        val BLE_PERMISSIONS_API_31: List<String> = listOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
        )

        /**
         * Runtime BLE permission required before scanning on **API < 31**: BLE scan results are
         * location-sensitive, so the platform requires `ACCESS_FINE_LOCATION` (declared
         * `maxSdkVersion="30"` in the manifest). The dedicated `BLUETOOTH_*` runtime permissions
         * do not exist below API 31, and the legacy `BLUETOOTH`/`BLUETOOTH_ADMIN` install-time
         * permissions are not runtime-grantable, so `ACCESS_FINE_LOCATION` is the runtime grant
         * the gate must require here. Pinned order.
         */
        val BLE_PERMISSIONS_LEGACY: List<String> = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
        )

        /**
         * Back-compat alias for the API 31+ runtime BLE permission set ([BLE_PERMISSIONS_API_31]).
         * Retained so existing callers/tests referencing `BLE_PERMISSIONS` keep compiling; new
         * code should consult the SDK-aware instance property [requiredBlePermissions].
         */
        val BLE_PERMISSIONS: List<String> = BLE_PERMISSIONS_API_31

        /** Microphone permission required before capture. */
        val AUDIO_PERMISSIONS: List<String> = listOf(Manifest.permission.RECORD_AUDIO)

        /**
         * The API 31+ full required set (BLE 31+ permissions + audio). Retained as a stable
         * constant for callers/tests; the SDK-aware per-instance set is [requiredPermissions].
         */
        val REQUIRED_PERMISSIONS: List<String> = BLE_PERMISSIONS_API_31 + AUDIO_PERMISSIONS
    }
}
