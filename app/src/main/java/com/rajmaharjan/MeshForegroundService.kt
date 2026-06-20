package com.rajmaharjan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.rajmaharjan.audio.AudioCapture
import com.rajmaharjan.audio.AudioPlayback
import com.rajmaharjan.ble.AndroidBleTransport
import com.rajmaharjan.ble.CallbackDispatcher
import com.rajmaharjan.ble.DeviceAddressResolver
import com.rajmaharjan.ble.MeshGattDataPlane
import com.rajmaharjan.connection.ConnectionEventListener
import com.rajmaharjan.connection.ConnectionEventSource
import com.rajmaharjan.connection.MonotonicClock
import com.rajmaharjan.routing.Clock
import com.rajmaharjan.serialization.DeviceId
import com.rajmaharjan.ui.bridge.MeshStateBus
import com.rajmaharjan.ui.viewmodel.StateMappers
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Long-running **foreground service** (T9) that hosts the mesh: ongoing BLE
 * scan/connect/advertise + mic capture, owning the [MeshNode] lifecycle for as long as
 * the intercom is active (AC-22: capture stays alive across reconnect).
 *
 * ## Why a foreground service
 *
 * The mesh must keep scanning, relaying, and capturing audio while the app is
 * backgrounded; that is exactly the foreground-service use case
 * (`connectedDevice` + `microphone` types — declared in the manifest by **T10**, not
 * here). This class owns the runtime lifecycle: it starts the transport + capture on
 * [onStartCommand] and tears everything down on [onDestroy].
 *
 * ## Lifecycle-scoped coroutines (android.md — NO GlobalScope)
 *
 * The service owns a single [CoroutineScope] ([meshScope]) built on a [SupervisorJob] so
 * one failed child never tears down the others, dispatched on [Dispatchers.Default] (CPU
 * work — codec/serialize/route; the BLE binder-thread marshalling is the transport's own
 * injected dispatcher). The scope is **cancelled in [onDestroy]**, which cancels every
 * coroutine it launched — no work, timers, or captures outlive the service. There is **no
 * `GlobalScope`** and no hardcoded global dispatcher reference held past teardown.
 *
 * ## Wiring boundary
 *
 * Assembling the concrete [MeshNode] (real `AndroidBleTransport`, `AudioRecord`/`AudioTrack`
 * seams, the connection/routing/channel/security graph) and the periodic tick loops
 * (capture→send, routing pump, reconnect pump) is the production wiring performed against
 * the seams the layers expose. Those concrete Android collaborators are device-gated; the
 * **composition logic** they feed is [MeshNode], which is unit-tested off-device
 * (`MeshNodeTest`). This service is the host/lifecycle shell, kept thin per android.md
 * ("keep the UI/host a thin shell over the layers").
 */
class MeshForegroundService : Service() {

    /**
     * The dispatcher the lifecycle [meshScope] runs the CPU-bound mesh work on. Not
     * currently injectable — uses [Dispatchers.Default] directly. Production uses the
     * default; swap via subclass or factory if a test dispatcher is ever needed here.
     */
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default

    /**
     * Lifecycle-scoped coroutine scope. [SupervisorJob] isolates child failures; uses
     * [Dispatchers.Default] directly (not currently injectable — see [defaultDispatcher]).
     * Cancelled in [onDestroy] so nothing outlives the service (no `GlobalScope`).
     */
    private val meshScope: CoroutineScope =
        CoroutineScope(SupervisorJob() + defaultDispatcher)

    /**
     * The pure-Kotlin assembly/teardown seam this service hosts (T14, AC-34). Assembled by
     * [startMesh] from the real Context-backed factories + [meshScope] + a real
     * [PermissionGate]; held so [stopMesh] / [onDestroy] can tear it down. Null until
     * started / after teardown.
     */
    private var assembly: MeshAssembly? = null

    /**
     * Single off-binder-thread worker shared by the transport + data plane callbacks (no
     * `GlobalScope`, no hardcoded `Dispatchers`). Torn down with the service.
     */
    private val callbackWorker = Executors.newSingleThreadExecutor()

    /**
     * CPU wake lock held during the mesh session so the device does not sleep between
     * capture ticks. Acquired in [startMesh], released in [stopMesh]. Null outside the
     * active session.
     */
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    /**
     * Promote to the foreground with an ongoing notification and start the mesh. Sticky
     * so the OS restarts the service (and re-establishes the mesh) if it is killed while
     * the intercom is meant to be running.
     *
     * [startMesh] is dispatched off the main thread so GATT/AudioRecord construction does
     * not block the main looper.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Control actions (stop / PTT) are additive UI-control hooks that DO NOT promote or
        // re-promote the service: handle them before the permission/promotion path so the
        // fail-closed re-check + start/stop ordering below is reached only by the start path.
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PTT_DOWN -> {
                // PTT control signal: forwarded to the assembly's transmit flag off the main
                // thread (non-blocking). The FROZEN capture pump is unchanged.
                meshScope.launch { assembly?.setTransmitting(true) }
                return START_STICKY
            }
            ACTION_PTT_UP -> {
                meshScope.launch { assembly?.setTransmitting(false) }
                return START_STICKY
            }
            else -> Unit // start path (null action / explicit start) falls through unchanged.
        }

        val permissions = PermissionGate(
            isGranted = { perm ->
                ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
            },
        )
        // A microphone|connectedDevice FGS throws SecurityException on API 34+ if a required
        // grant is missing at promotion time (e.g. OS-restarted sticky service after the user
        // revoked the mic permission). Fail safe: do not promote, stop instead of crashing.
        if (!permissions.hasAllRequiredPermissions()) {
            MeshStateBus.publishServicePhase(StateMappers.ServicePhase.Error("Permissions required"))
            stopSelf()
            return START_NOT_STICKY
        }

        // Check for BT adapter availability before promoting — if BLE is not usable at all
        // (e.g. device has no BT adapter), stop rather than running a no-op mesh session.
        // Permissions are already checked above; this guard is specifically for adapter-null.
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        if (btManager?.adapter == null) {
            android.util.Log.w(TAG, "BT adapter unavailable; stopping")
            MeshStateBus.publishServicePhase(StateMappers.ServicePhase.Error("Bluetooth unavailable"))
            stopSelf()
            return START_NOT_STICKY
        }

        // Additive UI-state publish: the mesh is being promoted/assembled (Starting → Running).
        MeshStateBus.publishServicePhase(StateMappers.ServicePhase.Starting)

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
        // Launch startMesh() off-main so heavy construction (GATT server, AudioRecord) does
        // not block the main looper (android.md: keep the main thread unblocked).
        meshScope.launch { startMesh() }
        return START_STICKY
    }

    /** This is a started (not bound) service. */
    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Tear down cleanly: cancel the lifecycle scope (stops every launched coroutine —
     * capture loop, routing/reconnect pumps), stop the mesh collaborators, and drop the
     * [MeshNode] reference. After this, no mesh work continues.
     */
    override fun onDestroy() {
        stopMesh()
        meshScope.cancel() // cancels all children; no coroutine outlives the service
        callbackWorker.shutdownNow()
        super.onDestroy()
    }

    /**
     * Assemble + start the mesh host (T14, AC-34). Builds a [MeshAssembly] from the real
     * Context-backed [MeshAssembly.Factories] (`AndroidBleTransport`, the GATT data plane,
     * `AudioRecord`/`AudioTrack` seams), the lifecycle-scoped [meshScope], real clocks, and
     * a real [PermissionGate] backed by [ContextCompat.checkSelfPermission]. The assembly
     * owns local-identity creation, the object graph, the real observability sinks, the
     * PermissionGate-gated BLE/mic starts, and the pumps. Idempotent.
     *
     * Uses [android.os.SystemClock.elapsedRealtime] (monotonic) for the routing clock so
     * route freshness/expiry is not affected by wall-clock jumps (e.g. NTP corrections).
     */
    private fun startMesh() {
        if (assembly != null) return

        // Acquire a CPU wake lock so the device does not sleep between capture ticks.
        // 10-minute timeout: the service is sticky so the OS can restart it; the lock is
        // released explicitly in stopMesh() and the timeout provides an OS safety net.
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).also {
            it.acquire(10 * 60 * 1_000L) // 10 min safety timeout; released in stopMesh()
        }

        val permissionGate = PermissionGate(
            isGranted = { perm ->
                ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
            },
        )
        val built = MeshAssembly(
            scope = meshScope,
            routingClock = Clock { android.os.SystemClock.elapsedRealtime() },
            reconnectClock = MonotonicClock { System.nanoTime() / 1_000_000L },
            permissions = permissionGate,
            factories = AndroidFactories(),
            // REAL observability sinks (GUARDS Observability / Privacy — non-secret only,
            // NEVER key material). The drop/pairing context (deviceId, reason, seq) is logged.
            onPairingResult = { outcome ->
                android.util.Log.i(TAG, "pairing: ${outcome::class.simpleName} deviceId=${outcome.deviceId}")
            },
            onDrop = { drop ->
                android.util.Log.i(TAG, "drop: ${drop.reason} ${drop.detail}")
            },
            // Additive UI-state publisher (T3): the assembly tees its EXISTING ConnectionEvent
            // listener + pairing sink + declared channels into the bus. Observation only — it
            // does NOT alter protocol, security, ordering, or the capture pump.
            statePublisher = MeshStateBus,
        )
        assembly = built
        built.start()
        MeshStateBus.publishServicePhase(StateMappers.ServicePhase.Running)
    }

    /** Stop the mesh collaborators (transport, GATT server, capture, playback). Idempotent. */
    private fun stopMesh() {
        assembly?.stop()
        assembly = null
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        wakeLock = null
        // Additive UI-state publish: clear all UI state (drops the subscription action + peers)
        // and mark the service stopped so nothing leaks across sessions (R7).
        MeshStateBus.reset()
        MeshStateBus.publishServicePhase(StateMappers.ServicePhase.Stopped)
    }

    /**
     * Real, Context-backed [MeshAssembly.Factories]: the genuinely Android-bound
     * collaborators the pure-Kotlin assembly composes. Exercised on-device only (the JVM
     * `MeshAssemblyTest` substitutes fakes for all of these).
     */
    private inner class AndroidFactories : MeshAssembly.Factories {

        /** Address↔id resolution, shared between the transport (discovery) and the data plane. */
        private val resolver = DeviceAddressResolver { addressToId[it] }
        private val addressToId = ConcurrentHashMap<String, DeviceId>()
        private val dispatcher = CallbackDispatcher { block -> callbackWorker.execute(block) }
        private val openGatts = ConcurrentHashMap<DeviceId, android.bluetooth.BluetoothGatt>()

        private val bluetoothManager: BluetoothManager?
            get() = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

        override fun createTransport(selfId: DeviceId): MeshAssembly.MeshTransport {
            val manager = bluetoothManager
            val adapter = manager?.adapter
            val androidTransport = if (adapter != null) {
                AndroidBleTransport(
                    context = this@MeshForegroundService,
                    adapter = adapter,
                    selfDeviceId = selfId,
                    resolver = resolver,
                    dispatcher = dispatcher,
                )
            } else {
                null
            }
            return object : MeshAssembly.MeshTransport {
                override fun subscribe(
                    listener: ConnectionEventListener,
                ): ConnectionEventSource.Subscription =
                    androidTransport?.subscribe(listener)
                        ?: ConnectionEventSource.Subscription { }

                override fun start() {
                    androidTransport?.start()
                }

                override fun startDiscovery() {
                    androidTransport?.startAdvertising()
                    androidTransport?.startScan()
                }

                override fun connect(deviceId: DeviceId) {
                    androidTransport?.connect(deviceId)
                }

                override fun stop() {
                    androidTransport?.stop()
                }
            }
        }

        override fun createDataPlane(
            inboundSink: (ByteArray) -> Unit,
        ): MeshAssembly.MeshDataPlane {
            val manager = bluetoothManager
            val plane = if (manager != null) {
                MeshGattDataPlane(
                    context = this@MeshForegroundService,
                    bluetoothManager = manager,
                    dispatcher = dispatcher,
                    inboundSink = inboundSink,
                    gattLookup = { openGatts[it] },
                ).also { it.setSenderResolver(resolver) }
            } else {
                null
            }
            return object : MeshAssembly.MeshDataPlane {
                override val link: MeshNode.PacketLink =
                    plane?.link ?: MeshNode.PacketLink { _, _ -> }

                override fun start() {
                    plane?.start()
                }

                override fun stop() {
                    plane?.stop()
                }
            }
        }

        override fun createCapture(): AudioCapture = AndroidAudioCapture()

        override fun createPlayback(): AudioPlayback = AndroidAudioPlayback()
    }

    /** Build the ongoing foreground notification (required for a foreground service). */
    private fun buildNotification(): Notification {
        val builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
        return builder
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Mesh intercom active")
            .setSmallIcon(R.drawable.ic_mesh_notification)
            .setOngoing(true)
            .build()
    }

    /** Register the notification channel (API 26+ requirement) once, idempotently. */
    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Mesh intercom",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Keeps the BLE mesh intercom running in the background." },
        )
    }

    /**
     * `AudioRecord`-backed [AudioCapture] (device-gated). Honours the AC-22 dropout
     * contract: [readFrame] returns `null` (never throws) when capture is not currently
     * active, so a dropout during reconnect is non-fatal and capture resumes when restored.
     * The caller (the assembly's capture pump) only starts this after the audio grant holds.
     *
     * Construction is lazy so [AudioRecord] is only allocated on first use (avoids an
     * allocation on devices/sessions where capture never starts).
     */
    @Suppress("MissingPermission")
    private class AndroidAudioCapture : AudioCapture, AutoCloseable {
        private val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(FRAME_BYTES)

        private val record: AudioRecord? by lazy {
            try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer,
                ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
            } catch (_: Exception) {
                null
            }
        }

        override val isCapturing: Boolean
            get() = record?.recordingState == AudioRecord.RECORDSTATE_RECORDING

        override fun readFrame(): ByteArray? {
            val r = record ?: return null
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { r.startRecording() }
                if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    // One-time observability: log when startRecording fails permanently so
                    // a capture failure does not silently disappear (AC-22 observability).
                    android.util.Log.w(TAG, "AudioRecord.startRecording() failed; dropping frame (non-fatal)")
                    return null
                }
            }
            val buffer = ByteArray(FRAME_BYTES)
            val read = runCatching { r.read(buffer, 0, buffer.size) }.getOrDefault(0)
            if (read <= 0) return null // dropout: no frame this tick (non-fatal, AC-22)
            return if (read == buffer.size) buffer else buffer.copyOf(read)
        }

        override fun close() {
            runCatching { record?.stop() }
            runCatching { record?.release() }
        }
    }

    /**
     * `AudioTrack`-backed [AudioPlayback] (device-gated). Implements [AutoCloseable] so
     * [MeshAssembly.stop] can release the [AudioTrack] when the mesh session ends —
     * preventing the track from being held open beyond the service lifetime.
     */
    private class AndroidAudioPlayback : AudioPlayback, AutoCloseable {
        private val track: AudioTrack? =
            try {
                val minBuffer = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(FRAME_BYTES)
                @Suppress("DEPRECATION")
                AudioTrack(
                    android.media.AudioManager.STREAM_VOICE_CALL,
                    SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuffer,
                    AudioTrack.MODE_STREAM,
                ).takeIf { it.state == AudioTrack.STATE_INITIALIZED }
            } catch (_: Exception) {
                null
            }

        override fun play(frame: ByteArray) {
            val t = track ?: return
            if (t.playState != AudioTrack.PLAYSTATE_PLAYING) runCatching { t.play() }
            runCatching { t.write(frame, 0, frame.size) }
        }

        override fun close() {
            runCatching { track?.stop() }
            runCatching { track?.release() }
        }
    }

    companion object {
        /** Explicit-`Intent` action: stop the running mesh service (UI overflow "Stop intercom"). */
        const val ACTION_STOP = "com.rajmaharjan.action.STOP"

        /** Explicit-`Intent` action: PTT pressed (begin transmit). Non-blocking control signal. */
        const val ACTION_PTT_DOWN = "com.rajmaharjan.action.PTT_DOWN"

        /** Explicit-`Intent` action: PTT released (end transmit). Non-blocking control signal. */
        const val ACTION_PTT_UP = "com.rajmaharjan.action.PTT_UP"

        const val NOTIFICATION_CHANNEL_ID = "mesh_intercom"
        const val NOTIFICATION_ID = 1001
        const val TAG = "MeshForegroundService"
        const val WAKE_LOCK_TAG = "SaMesh:capture"

        /** Mono PCM-16 capture/playback sample rate (8 kHz — voice intercom). */
        const val SAMPLE_RATE_HZ = 8_000

        /** Bytes per captured audio frame handed to the codec (20 ms of mono PCM-16 @ 8 kHz). */
        const val FRAME_BYTES = 320
    }
}
