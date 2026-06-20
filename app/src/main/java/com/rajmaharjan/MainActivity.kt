package com.rajmaharjan

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * App entry point (T15, AC-37) — a **thin shell** (android.md "keep the UI/host a thin shell
 * over the layers") that owns **no** mesh logic. Its only job is the runtime
 * permission → foreground-service start handoff so the app is reachable from the launcher.
 *
 * ## Flow
 *
 * On launch, build a [PermissionGate] backed by [ContextCompat.checkSelfPermission] (and the
 * default [android.os.Build.VERSION.SDK_INT], so the SDK-aware BLE set is correct on this device).
 * Ask the gate for [PermissionGate.missingPermissions] — the set actually missing on *this*
 * device — and **request exactly those** (never assume a fixed set). If nothing is missing,
 * start the service directly; otherwise launch the AndroidX
 * [ActivityResultContracts.RequestMultiplePermissions] request for that exact set.
 *
 * On the result, **re-check** via [PermissionGate.hasAllRequiredPermissions] (request-before-start;
 * never start the `connectedDevice`/`microphone` foreground service without the grants — doing so
 * crashes on API 34+). If all required grants now hold, start the service; if the user denied,
 * surface a minimal retry prompt (a Toast — no feature UI in scope) and re-request on the next
 * launch. The activity holds no transport, codec, or routing state.
 */
class MainActivity : AppCompatActivity() {

    /**
     * Fail-closed permission gate backed by [ContextCompat.checkSelfPermission] and the running
     * OS API level. Re-read on each entry point so a later revocation is reflected (crash-safe:
     * the service is never started without a live re-check).
     */
    private val permissionGate: PermissionGate
        get() = PermissionGate(
            isGranted = { perm ->
                ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
            },
        )

    /**
     * AndroidX multi-permission request launcher. On result it ignores the (partial) grant map and
     * re-checks the authoritative [PermissionGate]: if every required grant now holds, start the
     * service; otherwise show a minimal retry prompt.
     */
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (permissionGate.hasAllRequiredPermissions()) {
                startMeshService()
            } else {
                Toast.makeText(
                    this,
                    PERMISSIONS_REQUIRED_MESSAGE,
                    Toast.LENGTH_LONG,
                ).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        requestPermissionsThenStart()
    }

    /**
     * Request exactly the [PermissionGate]-reported missing permissions, then start the service.
     * If none are missing, start directly (still gated by the gate, not an assumption).
     */
    private fun requestPermissionsThenStart() {
        val missing = permissionGate.missingPermissions()
        if (missing.isEmpty()) {
            startMeshService()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    /**
     * Start the mesh foreground service. Pre-condition: all required grants hold (callers re-check
     * via the gate first) — required because starting a `connectedDevice`/`microphone` foreground
     * service without its grants crashes on API 34+.
     */
    private fun startMeshService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, MeshForegroundService::class.java),
        )
    }

    private companion object {
        /**
         * Minimal denial retry prompt (no feature UI in scope per T15). Shown when the user
         * denied a required grant; the request re-runs on the next launch.
         */
        const val PERMISSIONS_REQUIRED_MESSAGE =
            "Bluetooth and microphone permissions are required to run the mesh intercom."
    }
}
