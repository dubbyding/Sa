package com.rajmaharjan

import android.Manifest
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for [PermissionGate] (T10). Drives the gate with a fake grant set instead of a
 * real `Context`, asserting the fail-closed, all-required semantics (GUARDS Auth/Permissions:
 * never weaken permission checks). Covers: all granted → predicates true; each single missing
 * permission → the relevant predicate false and the permission listed in [missingPermissions];
 * the BLE and audio predicates are independent.
 *
 * The R3 SDK-aware fix means the required-BLE set differs by OS version, so every test pins
 * [Build.VERSION_CODES] explicitly via the injected `sdkInt` (off-device, fully JVM-testable):
 * the original behaviour tests pin **API 31+** (the dedicated `BLUETOOTH_*` set); a new pair of
 * tests cover the **API < 31** branch (which must require `ACCESS_FINE_LOCATION`).
 */
class PermissionGateTest {

    private val api31 = Build.VERSION_CODES.S // 31
    private val api30 = Build.VERSION_CODES.R // 30 (< 31)

    /** Builds a gate at [sdkInt] whose checker grants exactly [granted]. */
    private fun gateGranting(granted: Set<String>, sdkInt: Int = api31): PermissionGate =
        PermissionGate({ perm -> perm in granted }, sdkInt)

    private val allRequired31: Set<String> = PermissionGate.REQUIRED_PERMISSIONS.toSet()

    @Test
    fun `all granted - every predicate true and nothing missing`() {
        val gate = gateGranting(allRequired31)

        assertTrue(gate.hasBlePermissions())
        assertTrue(gate.hasAudioPermission())
        assertTrue(gate.hasAllRequiredPermissions())
        assertTrue(gate.missingPermissions().isEmpty())
    }

    @Test
    fun `none granted - every predicate false and all listed missing`() {
        val gate = gateGranting(emptySet())

        assertFalse(gate.hasBlePermissions())
        assertFalse(gate.hasAudioPermission())
        assertFalse(gate.hasAllRequiredPermissions())
        assertEquals(PermissionGate.REQUIRED_PERMISSIONS, gate.missingPermissions())
    }

    @Test
    fun `missing BLUETOOTH_SCAN - ble false and scan listed missing`() {
        val gate = gateGranting(allRequired31 - Manifest.permission.BLUETOOTH_SCAN)

        assertFalse(gate.hasBlePermissions())
        assertFalse(gate.hasAllRequiredPermissions())
        assertTrue(Manifest.permission.BLUETOOTH_SCAN in gate.missingPermissions())
        // Audio is unaffected by a missing BLE grant.
        assertTrue(gate.hasAudioPermission())
    }

    @Test
    fun `missing BLUETOOTH_CONNECT - ble false and connect listed missing`() {
        val gate = gateGranting(allRequired31 - Manifest.permission.BLUETOOTH_CONNECT)

        assertFalse(gate.hasBlePermissions())
        assertTrue(Manifest.permission.BLUETOOTH_CONNECT in gate.missingPermissions())
        assertTrue(gate.hasAudioPermission())
    }

    @Test
    fun `missing BLUETOOTH_ADVERTISE - ble false and advertise listed missing`() {
        val gate = gateGranting(allRequired31 - Manifest.permission.BLUETOOTH_ADVERTISE)

        assertFalse(gate.hasBlePermissions())
        assertTrue(Manifest.permission.BLUETOOTH_ADVERTISE in gate.missingPermissions())
        assertTrue(gate.hasAudioPermission())
    }

    @Test
    fun `missing RECORD_AUDIO - audio false but ble still true`() {
        val gate = gateGranting(allRequired31 - Manifest.permission.RECORD_AUDIO)

        assertFalse(gate.hasAudioPermission())
        assertFalse(gate.hasAllRequiredPermissions())
        assertTrue(Manifest.permission.RECORD_AUDIO in gate.missingPermissions())
        // BLE is independent of the audio grant.
        assertTrue(gate.hasBlePermissions())
    }

    @Test
    fun `only ble granted - ble true audio false`() {
        val gate = gateGranting(PermissionGate.BLE_PERMISSIONS.toSet())

        assertTrue(gate.hasBlePermissions())
        assertFalse(gate.hasAudioPermission())
        assertFalse(gate.hasAllRequiredPermissions())
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), gate.missingPermissions())
    }

    @Test
    fun `only audio granted - audio true ble false`() {
        val gate = gateGranting(setOf(Manifest.permission.RECORD_AUDIO))

        assertTrue(gate.hasAudioPermission())
        assertFalse(gate.hasBlePermissions())
        assertFalse(gate.hasAllRequiredPermissions())
        assertEquals(PermissionGate.BLE_PERMISSIONS, gate.missingPermissions())
    }

    // ---- R3: SDK-aware required-BLE set ---------------------------------------------------

    @Test
    fun `api 31 plus - required ble set is the three bluetooth perms, no location required`() {
        val gate = gateGranting(emptySet(), sdkInt = api31)

        assertEquals(PermissionGate.BLE_PERMISSIONS_API_31, gate.requiredBlePermissions)
        // ACCESS_FINE_LOCATION is NOT required on API 31+.
        assertFalse(Manifest.permission.ACCESS_FINE_LOCATION in gate.requiredBlePermissions)
        assertFalse(Manifest.permission.ACCESS_FINE_LOCATION in gate.missingPermissions())
    }

    @Test
    fun `api 31 plus - granting the three bluetooth perms satisfies hasBlePermissions`() {
        val gate = gateGranting(PermissionGate.BLE_PERMISSIONS_API_31.toSet(), sdkInt = api31)

        assertTrue(gate.hasBlePermissions())
    }

    @Test
    fun `api below 31 - required ble set includes ACCESS_FINE_LOCATION`() {
        val gate = gateGranting(emptySet(), sdkInt = api30)

        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in gate.requiredBlePermissions)
        // The API 31+ dedicated permissions are NOT in the legacy required set.
        assertFalse(Manifest.permission.BLUETOOTH_SCAN in gate.requiredBlePermissions)
        assertFalse(Manifest.permission.BLUETOOTH_CONNECT in gate.requiredBlePermissions)
        assertFalse(Manifest.permission.BLUETOOTH_ADVERTISE in gate.requiredBlePermissions)
    }

    @Test
    fun `api below 31 - missing ACCESS_FINE_LOCATION makes hasBlePermissions false and lists it`() {
        // Below 31 the dedicated BLUETOOTH_* grants exist but are irrelevant; only location matters.
        val granted = PermissionGate.BLE_PERMISSIONS_API_31.toSet() +
            Manifest.permission.RECORD_AUDIO
        val gate = gateGranting(granted, sdkInt = api30)

        assertFalse(gate.hasBlePermissions())
        assertFalse(gate.hasAllRequiredPermissions())
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in gate.missingPermissions())
    }

    @Test
    fun `api below 31 - granting ACCESS_FINE_LOCATION satisfies hasBlePermissions`() {
        val gate = gateGranting(setOf(Manifest.permission.ACCESS_FINE_LOCATION), sdkInt = api30)

        assertTrue(gate.hasBlePermissions())
        assertFalse(gate.hasAudioPermission()) // audio still independent
    }

    @Test
    fun `api below 31 - all required granted satisfies everything`() {
        val granted = setOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.RECORD_AUDIO,
        )
        val gate = gateGranting(granted, sdkInt = api30)

        assertTrue(gate.hasBlePermissions())
        assertTrue(gate.hasAudioPermission())
        assertTrue(gate.hasAllRequiredPermissions())
        assertTrue(gate.missingPermissions().isEmpty())
    }
}
