package com.rajmaharjan

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.ViewModelProvider
import androidx.core.content.ContextCompat
import com.rajmaharjan.ui.IntercomApp
import com.rajmaharjan.ui.viewmodel.IntercomViewModel
import com.rajmaharjan.ui.viewmodel.PermissionRowUiState
import com.rajmaharjan.ui.viewmodel.StateMappers

/**
 * App entry point (T9) — a thin shell that owns the runtime permission → foreground-service
 * handoff and hosts the Compose UI.
 *
 * ## Fail-closed permission path
 *
 * The authoritative gate is [PermissionGate.hasAllRequiredPermissions] backed by live
 * [ContextCompat.checkSelfPermission] calls. The OS request-result map is NEVER used to
 * decide whether to start the service — only the gate's own re-check is trusted. This
 * prevents a grant-map partial-result from bypassing the gate on API 34+ (where starting a
 * `connectedDevice`/`microphone` foreground service without the grants crashes the process).
 *
 * ## refreshPermissions before setContent
 *
 * [IntercomViewModel.refreshPermissions] is called with the live gate snapshot BEFORE
 * [setContent] so that [IntercomUiState.onboarding] is already correct on the first frame,
 * avoiding a Loading → Needed flash when all permissions are already granted.
 *
 * ## ViewModel seams
 *
 * [IntercomViewModel] is injected with two Activity-backed seams:
 * - [IntercomViewModel.ServiceCommander] — sends start/stop/PTT Intents to [MeshForegroundService].
 * - [IntercomViewModel.PermissionsView] — reads the gate, launches the OS request, opens Settings.
 *
 * The activity holds no mesh, transport, or codec state.
 */
class MainActivity : ComponentActivity() {

    /**
     * Fail-closed permission gate. Re-read on every access (computed property backed by live
     * [ContextCompat.checkSelfPermission]) so revocations are reflected without state drift.
     */
    private val permissionGate: PermissionGate
        get() = PermissionGate(
            isGranted = { perm ->
                ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
            },
        )

    private val viewModel: IntercomViewModel by viewModels {
        intercomViewModelFactory()
    }

    /**
     * OS multi-permission request launcher. The result map is **ignored** — fail-closed:
     * we re-read the gate. On return we push a fresh [StateMappers.PermissionSnapshot] to the
     * ViewModel so onboarding state updates reflect the actual grant verdict.
     *
     * If the gate now reports all granted, the service is started.
     */
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            // Ignore the result map — trust only the gate.
            val gate = permissionGate
            viewModel.refreshPermissions(gate.toSnapshot(userDeniedThisRound = true))
            if (gate.hasAllRequiredPermissions()) {
                startMeshService()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Push the initial permission snapshot BEFORE setContent to avoid an onboarding flicker
        // on devices where all permissions are already granted (carry-forward from PLAN §4 I3).
        val gate = permissionGate
        viewModel.refreshPermissions(gate.toSnapshot())

        setContent { IntercomApp(viewModel = viewModel) }

        // Start the service now if everything is already granted; otherwise request.
        if (gate.hasAllRequiredPermissions()) {
            startMeshService()
        } else {
            val missing = gate.missingPermissions()
            if (missing.isNotEmpty()) {
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    // ── Service Intents ───────────────────────────────────────────────────────

    private fun startMeshService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, MeshForegroundService::class.java),
        )
    }

    private fun stopMeshService() {
        startService(
            Intent(this, MeshForegroundService::class.java).apply {
                action = MeshForegroundService.ACTION_STOP
            },
        )
    }

    private fun sendPttDown() {
        startService(
            Intent(this, MeshForegroundService::class.java).apply {
                action = MeshForegroundService.ACTION_PTT_DOWN
            },
        )
    }

    private fun sendPttUp() {
        startService(
            Intent(this, MeshForegroundService::class.java).apply {
                action = MeshForegroundService.ACTION_PTT_UP
            },
        )
    }

    // ── ViewModel factory ─────────────────────────────────────────────────────

    /**
     * Build the [IntercomViewModel] with Activity-backed [IntercomViewModel.ServiceCommander]
     * and [IntercomViewModel.PermissionsView] seams. Called from the [viewModels] factory
     * lambda before [onCreate] proceeds.
     */
    private fun intercomViewModelFactory(): ViewModelProvider.Factory =
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                IntercomViewModel(
                    commander = object : IntercomViewModel.ServiceCommander {
                        override fun start() = startMeshService()
                        override fun stop() = stopMeshService()
                        override fun pttDown() = sendPttDown()
                        override fun pttUp() = sendPttUp()
                    },
                    permissions = object : IntercomViewModel.PermissionsView {
                        override fun isAudioGranted(): Boolean =
                            permissionGate.hasAudioPermission()

                        override fun requestMissing() {
                            val missing = permissionGate.missingPermissions()
                            if (missing.isNotEmpty()) {
                                permissionLauncher.launch(missing.toTypedArray())
                            }
                        }

                        override fun openAppSettings() {
                            startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", packageName, null)
                                },
                            )
                        }

                        override fun label(permission: String): PermissionRowUiState =
                            permissionLabel(permission)
                    },
                ) as T
        }

    // ── Permission helpers ────────────────────────────────────────────────────

    /**
     * Build a [StateMappers.PermissionSnapshot] from the current gate state. The
     * [userDeniedThisRound] flag is set when called from the request-result callback to
     * differentiate [OnboardingUiState.Denied] from [OnboardingUiState.Needed].
     *
     * `permanentlyDenied` is determined by `shouldShowRequestPermissionRationale`: if a
     * required permission is still missing AND rationale should NOT be shown, the user has
     * chosen "Don't ask again".
     */
    private fun PermissionGate.toSnapshot(userDeniedThisRound: Boolean = false): StateMappers.PermissionSnapshot {
        val missing = missingPermissions()
        val allGranted = hasAllRequiredPermissions()
        val permanentlyDenied = !allGranted && missing.any { perm ->
            !shouldShowRequestPermissionRationale(perm)
        }
        return StateMappers.PermissionSnapshot(
            missing = missing,
            allGranted = allGranted,
            userDenied = userDeniedThisRound && missing.isNotEmpty(),
            permanentlyDenied = permanentlyDenied,
        )
    }

    /**
     * Map a raw Android permission constant to its display row (label, rationale, a11y string).
     * Used by [IntercomViewModel.PermissionsView.label] so the ViewModel stays Android-free.
     */
    private fun permissionLabel(permission: String): PermissionRowUiState = when {
        permission.contains("BLUETOOTH_SCAN", ignoreCase = true) -> PermissionRowUiState(
            permission = permission,
            label = "Bluetooth scan",
            rationale = "Required to find nearby riders",
            contentDescription = "Bluetooth scan permission, required to find nearby riders",
        )
        permission.contains("BLUETOOTH_CONNECT", ignoreCase = true) -> PermissionRowUiState(
            permission = permission,
            label = "Bluetooth connect",
            rationale = "Required to link with other devices",
            contentDescription = "Bluetooth connect permission, required to link with other devices",
        )
        permission.contains("BLUETOOTH_ADVERTISE", ignoreCase = true) -> PermissionRowUiState(
            permission = permission,
            label = "Bluetooth advertise",
            rationale = "Required to make this device discoverable",
            contentDescription = "Bluetooth advertise permission, required to make this device discoverable",
        )
        permission.contains("RECORD_AUDIO", ignoreCase = true) -> PermissionRowUiState(
            permission = permission,
            label = "Microphone",
            rationale = "Required to transmit voice over the mesh",
            contentDescription = "Microphone permission, required to transmit voice over the mesh",
        )
        permission.contains("LOCATION", ignoreCase = true) -> PermissionRowUiState(
            permission = permission,
            label = "Location",
            rationale = "Required for Bluetooth scanning on this Android version",
            contentDescription = "Location permission, required for Bluetooth scanning on this Android version",
        )
        else -> PermissionRowUiState(
            permission = permission,
            label = permission.substringAfterLast('.'),
            rationale = "Required for the mesh intercom",
            contentDescription = "${permission.substringAfterLast('.')} permission, required for the mesh intercom",
        )
    }
}
