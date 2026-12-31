package space.linuxct.glyphworks.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.TetheringInterface
import android.net.TetheringManager
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import space.linuxct.glyphworks.core.CellularStatus
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.core.PhoneStatusPort
import space.linuxct.glyphworks.core.PhoneStatusSnapshot
import space.linuxct.glyphworks.core.RingerStatus
import space.linuxct.glyphworks.core.WifiStatus

/** Shares a snapshot across readers; Android calls and callback writes stay off the render thread. */
internal class AndroidPhoneStatusPort(context: Context) : PhoneStatusPort {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val executor = app.mainExecutor
    private val requested = AtomicBoolean()
    @Volatile private var lastReadAt = 0L
    private val snapshots = MutableStateFlow(COLD)
    override val updates: StateFlow<PhoneStatusSnapshot> get() = snapshots
    private var latest: PhoneStatusSnapshot
        get() = snapshots.value
        set(value) { snapshots.value = value }
    private var session: Observation? = null
    private var legacyHotspot: LegacyHotspot? = null

    override fun snapshot(): PhoneStatusSnapshot {
        lastReadAt = SystemClock.uptimeMillis()
        requestObservation()
        return latest
    }

    fun refreshCellularPermission() {
        handler.post { session?.refreshCellularPermission() }
    }

    private fun requestObservation() {
        if (!requested.get() && requested.compareAndSet(false, true)) handler.post {
            val observation = Observation()
            session = observation
            observation.start()
            handler.postDelayed(expire, IDLE_MS)
        }
    }

    private val expire = object : Runnable {
        override fun run() {
            val remaining = IDLE_MS - (SystemClock.uptimeMillis() - lastReadAt)
            if (remaining > 0L) {
                handler.postDelayed(this, remaining)
                return
            }
            val old = session
            session = null
            latest = COLD
            old?.stop()
            requested.set(false)
            // A render can request status while we were unregistering callbacks.
            if (SystemClock.uptimeMillis() - lastReadAt < IDLE_MS) requestObservation()
        }
    }

    private inner class Observation {
        private val hasWifi = app.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)
        private val wifi = if (hasWifi) app.getSystemService(WifiManager::class.java) else null
        private val audio = app.getSystemService(AudioManager::class.java)
        private val camera = app.getSystemService(CameraManager::class.java)
        private val telephony = if (app.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            app.getSystemService(TelephonyManager::class.java)
        } else null
        private val torchModes = mutableMapOf<String, Boolean?>()
        private var unsubscribeHotspot: (() -> Unit)? = null
        private var observingSubscriptions = false
        private var subscription: CellularObservation? = null
        private var receiverRegistered = false
        private var torchRegistered = false

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (session !== this@Observation) return
                latest = when (intent.action) {
                    AudioManager.RINGER_MODE_CHANGED_ACTION -> latest.copy(ringer = readRinger())
                    Intent.ACTION_AIRPLANE_MODE_CHANGED -> latest.copy(airplane = readAirplane())
                    ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED -> {
                        refreshCellularSubscription()
                        return
                    }
                    else -> latest.copy(wifi = readWifi())
                }
            }
        }
        private val torch = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) = updateTorch(cameraId, enabled)
            override fun onTorchModeUnavailable(cameraId: String) = updateTorch(cameraId, null)
        }
        private val activeSubscription = object : TelephonyCallback(), TelephonyCallback.ActiveDataSubscriptionIdListener {
            override fun onActiveDataSubscriptionIdChanged(subId: Int) {
                if (session === this@Observation) refreshCellularSubscription()
            }
        }

        fun start() {
            val filter = IntentFilter().apply {
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                if (telephony != null) addAction(ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED)
                if (wifi != null) {
                    addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
                    addAction(WifiManager.RSSI_CHANGED_ACTION)
                    addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                }
            }
            // These are protected system broadcasts, some from services outside the system UID.
            receiverRegistered = platformRead {
                app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                true
            } == true
            if (camera != null) {
                torchRegistered = platformRead {
                    camera.registerTorchCallback(executor, torch)
                    true
                } == true
            }
            if (hasWifi) {
                if (Build.VERSION.SDK_INT >= 36) {
                    unsubscribeHotspot = platformRead { Api36Hotspot.observe(app, executor, ::updateHotspot) }
                } else {
                    // The typed Soft AP broadcast is not sticky. Keep this quiet listener once
                    // first used so a later session can still identify an already running AP.
                    if (legacyHotspot == null) legacyHotspot = LegacyHotspot().also { it.start() }
                }
            }
            latest = PhoneStatusSnapshot(
                wifi = readWifi(), ringer = readRinger(), airplane = readAirplane(), hotspot = legacyHotspot?.state,
                pending = buildSet {
                    if (torchRegistered) add(PhoneStatusKind.FLASHLIGHT)
                    if (unsubscribeHotspot != null) add(PhoneStatusKind.HOTSPOT)
                    if (telephony != null) add(PhoneStatusKind.CELLULAR)
                },
            )
            refreshCellularPermission()
        }

        @SuppressLint("MissingPermission")
        fun refreshCellularPermission() {
            val manager = telephony ?: return
            if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                if (observingSubscriptions) platformRead { manager.unregisterTelephonyCallback(activeSubscription) }
                observingSubscriptions = false
                clearSubscription()
                return
            }
            if (!observingSubscriptions) {
                observingSubscriptions = platformRead {
                    manager.registerTelephonyCallback(executor, activeSubscription)
                    true
                } == true
            }
            refreshCellularSubscription()
        }

        @SuppressLint("MissingPermission")
        private fun refreshCellularSubscription() {
            val manager = telephony ?: return
            if (!observingSubscriptions) return clearSubscription()
            val subId = platformRead {
                val active = SubscriptionManager.getActiveDataSubscriptionId()
                if (SubscriptionManager.isUsableSubscriptionId(active)) active else SubscriptionManager.getDefaultDataSubscriptionId()
            }
            if (subId == null || !SubscriptionManager.isUsableSubscriptionId(subId)) return clearSubscription()
            if (subId == subscription?.id) return
            val subManager = platformRead { manager.createForSubscriptionId(subId) } ?: return clearSubscription()
            subscription?.stop()
            val selected = CellularObservation(subId, subManager)
            subscription = selected
            if (!selected.start()) clearSubscription()
        }

        private fun clearSubscription() {
            val old = subscription
            subscription = null
            if (session === this) publishCellular(null, pending = false)
            old?.stop()
        }

        private fun publishCellular(value: CellularStatus?, pending: Boolean) {
            val current = latest
            val kind = PhoneStatusKind.CELLULAR
            val waiting = when {
                (kind in current.pending) == pending -> current.pending
                pending -> current.pending + kind
                else -> current.pending - kind
            }
            if (current.cellular != value || waiting !== current.pending) {
                latest = current.copy(cellular = value, pending = waiting)
            }
        }

        private inner class CellularObservation(val id: Int, private val manager: TelephonyManager) :
            TelephonyCallback(), TelephonyCallback.UserMobileDataStateListener,
            TelephonyCallback.DisplayInfoListener, TelephonyCallback.SignalStrengthsListener {
            private var dataEnabled: Boolean? = null
            private var generation: String? = null
            private var bars: Int? = null
            private var receivedSignal = false
            private var receivedDisplay = false
            private var registered = false

            @SuppressLint("MissingPermission")
            fun start(): Boolean {
                registered = platformRead {
                    manager.registerTelephonyCallback(executor, this)
                    true
                } == true
                if (!registered) return false
                // Android sends existing data and signal state on registration when available.
                generation = platformRead {
                    cellularGeneration(manager.dataNetworkType, TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NONE)
                }
                publish()
                return true
            }

            fun stop() {
                if (registered) platformRead { manager.unregisterTelephonyCallback(this) }
            }

            override fun onUserMobileDataStateChanged(enabled: Boolean) {
                dataEnabled = enabled
                publish()
            }

            override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
                receivedDisplay = true
                generation = cellularGeneration(info.networkType, info.overrideNetworkType)
                publish()
            }

            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                receivedSignal = true
                bars = cellularBars(signalStrength)
                publish()
            }

            private fun publish() {
                if (session !== this@Observation || subscription !== this) return
                val value = dataEnabled?.let { CellularStatus(it, generation, bars) }
                publishCellular(value, pending = dataEnabled == null || !receivedSignal || !receivedDisplay)
            }
        }

        private val wifiMaxLevel by lazy(LazyThreadSafetyMode.NONE) { platformRead { wifi?.maxSignalLevel } }

        @SuppressLint("MissingPermission") // ACCESS_WIFI_STATE suffices for the unredacted fields used here.
        @Suppress("DEPRECATION") // Exposes association before IP provisioning; location fields are not read.
        private fun readWifi(): WifiStatus? = platformRead {
            val manager = wifi ?: return@platformRead null
            val info = manager.connectionInfo ?: return@platformRead null
            when (info.supplicantState) {
                SupplicantState.COMPLETED -> WifiStatus(
                    true, platformRead { wifiMaxLevel?.let { wifiBars(info.rssi, it, manager::calculateSignalLevel) } },
                )
                SupplicantState.INVALID -> null
                else -> WifiStatus(false, null)
            }
        }

        private fun readRinger(): RingerStatus? = when (platformRead { audio?.ringerMode }) {
            AudioManager.RINGER_MODE_NORMAL -> RingerStatus.SOUND
            AudioManager.RINGER_MODE_VIBRATE -> RingerStatus.VIBRATE
            AudioManager.RINGER_MODE_SILENT -> RingerStatus.SILENT
            else -> null
        }

        private fun readAirplane(): Boolean? = when (platformRead {
            Settings.Global.getInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, -1)
        }) {
            0 -> false
            1 -> true
            else -> null
        }

        private fun updateTorch(cameraId: String, enabled: Boolean?) {
            if (session !== this) return
            torchModes[cameraId] = enabled
            val value = when {
                torchModes.containsValue(true) -> true
                torchModes.containsValue(null) -> null
                else -> false
            }
            if (latest.flashlight != value || PhoneStatusKind.FLASHLIGHT in latest.pending) {
                latest = latest.copy(flashlight = value, pending = latest.pending - PhoneStatusKind.FLASHLIGHT)
            }
        }

        private fun updateHotspot(enabled: Boolean?) {
            if (session === this && (latest.hotspot != enabled || PhoneStatusKind.HOTSPOT in latest.pending)) {
                latest = latest.copy(hotspot = enabled, pending = latest.pending - PhoneStatusKind.HOTSPOT)
            }
        }

        fun stop() {
            clearSubscription()
            if (observingSubscriptions) platformRead { telephony?.unregisterTelephonyCallback(activeSubscription) }
            unsubscribeHotspot?.invoke()
            if (torchRegistered) platformRead { camera?.unregisterTorchCallback(torch) }
            if (receiverRegistered) platformRead { app.unregisterReceiver(receiver) }
        }
    }

    private inner class LegacyHotspot : BroadcastReceiver() {
        var state: Boolean? = null
            private set
        private var receivedApState = false

        fun start() {
            val filter = IntentFilter(ACTION_WIFI_AP_STATE_CHANGED).apply { addAction(ACTION_TETHER_STATE_CHANGED) }
            val sticky = platformRead { app.registerReceiver(this, filter, Context.RECEIVER_EXPORTED) }
            if (sticky?.action == ACTION_TETHER_STATE_CHANGED) readTetherList(sticky)
        }

        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_WIFI_AP_STATE_CHANGED -> {
                    val update = legacyHotspotUpdate(
                        mode = intent.getIntExtra(EXTRA_WIFI_AP_MODE, -1),
                        state = intent.getIntExtra(EXTRA_WIFI_AP_STATE, -1),
                        previous = intent.getIntExtra(EXTRA_PREVIOUS_WIFI_AP_STATE, -1),
                    ) ?: return
                    receivedApState = true
                    state = update.enabled
                }
                ACTION_TETHER_STATE_CHANGED -> readTetherList(intent)
                else -> return
            }
            if (session != null && latest.hotspot != state) latest = latest.copy(hotspot = state)
        }

        private fun readTetherList(intent: Intent) {
            if (receivedApState) return
            // The sticky list has interface names, not types: nonempty is not proof of Wi-Fi.
            state = intent.getStringArrayListExtra(EXTRA_ACTIVE_TETHER)?.let { if (it.isEmpty()) false else null }
        }
    }

    private companion object {
        val COLD = PhoneStatusSnapshot(pending = PhoneStatusKind.entries.toSet())
        const val IDLE_MS = 10_000L
        const val ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED = "android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED"
        const val ACTION_WIFI_AP_STATE_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        const val ACTION_TETHER_STATE_CHANGED = "android.net.conn.TETHER_STATE_CHANGED"
        const val EXTRA_WIFI_AP_MODE = "android.net.wifi.extra.WIFI_AP_MODE"
        const val EXTRA_WIFI_AP_STATE = "wifi_state"
        const val EXTRA_PREVIOUS_WIFI_AP_STATE = "previous_wifi_state"
        const val EXTRA_ACTIVE_TETHER = "tetherArray"
    }
}

@RequiresApi(36)
private object Api36Hotspot {
    fun observe(app: Context, executor: Executor, update: (Boolean) -> Unit): (() -> Unit)? {
        val manager = app.getSystemService(TetheringManager::class.java) ?: return null
        val callback = object : TetheringManager.TetheringEventCallback {
            override fun onTetheredInterfacesChanged(interfaces: Set<TetheringInterface>) {
                update(interfaces.any { it.type == TetheringManager.TETHERING_WIFI })
            }
        }
        manager.registerTetheringEventCallback(executor, callback)
        return { platformRead { manager.unregisterTetheringEventCallback(callback) } }
    }
}

private inline fun <T> platformRead(read: () -> T): T? = try {
    read()
} catch (_: SecurityException) {
    null
} catch (_: UnsupportedOperationException) {
    null
} catch (_: IllegalStateException) {
    null
}

// Protected Soft AP broadcast constants from AOSP WifiManager (not public SDK constants on 33–35).
private const val TETHERED_AP_MODE = 1
private const val WIFI_AP_STATE_DISABLING = 10
private const val WIFI_AP_STATE_DISABLED = 11
private const val WIFI_AP_STATE_ENABLING = 12
private const val WIFI_AP_STATE_ENABLED = 13
private const val WIFI_AP_STATE_FAILED = 14

internal enum class LegacyHotspotUpdate(val enabled: Boolean?) { OFF(false), ON(true), UNAVAILABLE(null) }

internal fun legacyHotspotUpdate(mode: Int, state: Int, previous: Int): LegacyHotspotUpdate? {
    if (mode != TETHERED_AP_MODE) return null // Exclude Local Only Hotspot.
    return when (state) {
        WIFI_AP_STATE_DISABLED -> LegacyHotspotUpdate.OFF
        WIFI_AP_STATE_ENABLED -> LegacyHotspotUpdate.ON
        WIFI_AP_STATE_ENABLING -> LegacyHotspotUpdate.OFF.takeIf { previous == WIFI_AP_STATE_DISABLED }
        WIFI_AP_STATE_DISABLING -> LegacyHotspotUpdate.ON.takeIf { previous == WIFI_AP_STATE_ENABLED }
        WIFI_AP_STATE_FAILED -> LegacyHotspotUpdate.UNAVAILABLE
        else -> null
    }
}

internal inline fun wifiBars(rssi: Int, maxLevel: Int, levelOf: (Int) -> Int): Int? {
    if (rssi !in -126..0 || maxLevel <= 0) return null
    val level = levelOf(rssi)
    return if (level in 0..maxLevel) 1 + (level * 4 + maxLevel / 2) / maxLevel else null
}

private fun cellularBars(signal: SignalStrength): Int? =
    if (signal.cellSignalStrengths.isEmpty()) null else signal.level.coerceIn(0, 4) + 1

@Suppress("DEPRECATION") // The retired radio types can still be reported by some modems.
internal fun cellularGeneration(networkType: Int, override: Int): String? = when {
    networkType == TelephonyManager.NETWORK_TYPE_NR || override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
        override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED ||
        override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA_MMWAVE -> "5G"
    else -> when (networkType) {
        TelephonyManager.NETWORK_TYPE_LTE -> "4G"
        TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_EVDO_0, TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_EHRPD,
        TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
        TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_EDGE, TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT, TelephonyManager.NETWORK_TYPE_GSM, TelephonyManager.NETWORK_TYPE_IDEN -> "2G"
        else -> null
    }
}
