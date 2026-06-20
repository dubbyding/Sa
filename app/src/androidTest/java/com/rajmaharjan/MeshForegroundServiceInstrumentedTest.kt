package com.rajmaharjan

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * **Device-gated** instrumented lifecycle smoke for [MeshForegroundService] (T14) against the
 * real Android runtime.
 *
 * ## Why device-gated & additive (never a hard failure)
 *
 * The service assembles the real `AndroidBleTransport` + GATT data plane + `AudioRecord`/
 * `AudioTrack` graph, which requires BLE hardware and runtime grants. Per T14 this test is
 * **optional/additive**: every case starts with an [org.junit.Assume] pre-condition, so on CI,
 * an emulator, or a host without BLE/grants the case is **skipped** (not failed) — the suite
 * stays green. The genuinely runtime-bound assembly is exercised only on a real device.
 */
@RunWith(AndroidJUnit4::class)
class MeshForegroundServiceInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun assumeBleAndGrants() {
        val hasFeature = context.packageManager
            .hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        assumeTrue("no BLE feature on this device — skipping device-gated service smoke", hasFeature)

        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE)
        assumeNotNull("no BluetoothManager — skipping", manager)

        // Without the BLE/mic runtime grants a foreground service start would be a no-op assembly;
        // only run the live smoke when the grants are actually held (lab device).
        val gate = PermissionGate(
            isGranted = { perm ->
                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
            },
        )
        assumeTrue("required runtime permissions not granted — skipping", gate.hasAllRequiredPermissions())
    }

    @Test
    fun serviceStartsAndStopsCleanlyOnDevice() {
        assumeBleAndGrants()
        val intent = Intent(context, MeshForegroundService::class.java)

        // Start the foreground service: builds + starts the real MeshAssembly (identity, graph,
        // pumps, GATT server). Then stop it: tears the assembly down (transport/GATT/capture).
        val component = ContextCompat.startForegroundService(context, intent)
        assertNotNull("the foreground service component must resolve", component)

        // Allow assembly + pumps to spin up, then stop and let teardown complete.
        Thread.sleep(500)
        context.stopService(intent)
        Thread.sleep(500)
        // Reaching here without a crash is the smoke: assemble → run → clean teardown on-device.
    }
}
