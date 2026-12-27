package space.linuxct.glyphworks.key

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import space.linuxct.glyphworks.Core
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.DebugLog
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.ambient.GOOGLE_APP_PACKAGE
import space.linuxct.glyphworks.core.ambient.aiAppWindowEventsEnabled
import space.linuxct.glyphworks.ui.screenDisplayName
import space.linuxct.glyphworks.util.ScreenStateWatcher

/** Settings.Secure stores this class's component name. Never rename or move it. */
class EssentialKeyService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val counter = ClickCounter()
    private var expiry: Runnable? = null
    @Volatile private var lastConsumedPressAt = 0L
    private var observingAiAppWindows = false
    private val aiScreenState = ScreenStateWatcher(this) { on ->
        if (!on) Core.ports.ambientAiApp?.clear()
    }
    private val onServicePrefsChanged: (String) -> Unit = { key ->
        if (key == PrefKeys.USE_ACCESSIBILITY_SERVICE && !PrefKeys.wantsAccessibility(Core.prefs)) {
            updateKeyFilter()
            Core.ports.ambientAiApp?.clear()
            disableSelf()
        }
        if (key == PrefKeys.MASTER_TOGGLE || key == PrefKeys.EXTERNAL_CONTROL_ENABLED ||
            key == PrefKeys.EXTERNAL_KEY_OWNERSHIP
        ) {
            updateKeyFilter()
        }
        if (key == PrefKeys.AMBIENT_SHOW_AI_APP || key == PrefKeys.AI_APP_TOY_ENABLED ||
            key == PrefKeys.MASTER_TOGGLE
        ) {
            updateWindowEventFilter()
        }
    }

    override fun onCreate() {
        super.onCreate()
        Core.init(this)
        DebugLog.i(C, "onCreate")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Core.init(this)
        if (!PrefKeys.wantsAccessibility(Core.prefs)) {
            disableSelf()
            return
        }
        updateKeyFilter()
        if (!observingAiAppWindows) {
            observingAiAppWindows = true
            Core.prefs.addChangeListener(onServicePrefsChanged)
        }
        Core.ports.ambientAiApp?.clear()
        updateWindowEventFilter()
        Core.prefs.putLong(PrefKeys.SERVICE_HEARTBEAT, System.currentTimeMillis())
        Core.router.onAction = ::announce
        Core.arbiter.revive()
        DebugLog.i(C, "onServiceConnected: heartbeat written, session revived")
    }

    private fun announce(clicks: Int, action: KeyAction, screenId: String) {
        if (!Core.prefs.getBoolean(PrefKeys.KEY_ACTION_TOASTS, PrefKeys.KEY_ACTION_TOASTS_DEF)) return
        mainHandler.post {
            val presses = resources.getQuantityString(R.plurals.key_action_presses, clicks, clicks)
            val toy = screenDisplayName(this, screenId)
            val text = when (action) {
                KeyAction.TOY_ACTION -> getString(R.string.key_action_toy, presses, toy)
                KeyAction.NEXT_TOY -> getString(R.string.key_action_next, presses, toy)
                KeyAction.HOME -> getString(R.string.key_action_home, presses, toy)
                KeyAction.MENU_OPEN -> getString(R.string.key_action_menu_open, presses)
                KeyAction.MENU_PREVIEW_NEXT -> getString(R.string.key_action_menu_next, presses, toy)
                KeyAction.MENU_COMMIT -> getString(R.string.key_action_menu_commit, presses, toy)
                KeyAction.SWALLOWED -> getString(R.string.key_action_swallowed, presses)
                KeyAction.IGNORED -> getString(R.string.key_action_ignored, presses)
            }
            Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
        }
    }

    /** Release the actual Android key filter, not just our handler, so another mapper can use it. */
    private fun updateKeyFilter() {
        val capture = PrefKeys.capturesEssentialKey(Core.prefs)
        if (!capture) cancelKeyGesture()
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        val flags = if (capture) info.flags or flag else info.flags and flag.inv()
        if (info.flags != flags) {
            info.flags = flags
            serviceInfo = info
        }
    }

    private fun cancelKeyGesture() {
        expiry?.let(mainHandler::removeCallbacks)
        expiry = null
        counter.finish()
        mainHandler.removeCallbacks(longPress)
        captured.reset()
        capturedPress = false
        lastConsumedPressAt = 0L
        Core.router.cancelPendingPress()
    }

    private fun updateWindowEventFilter() {
        val optedIn = Core.prefs.aiAppWindowEventsEnabled()
        if (optedIn) {
            aiScreenState.start()
        } else {
            aiScreenState.stop()
            Core.ports.ambientAiApp?.clear()
        }
        val info = serviceInfo ?: return
        if (optedIn == info.packageNames.isNullOrEmpty()) return
        // Delivery must include non-AI apps to know when to remove the icon.
        info.packageNames = if (optedIn) null else ESSENTIAL_PACKAGES.toTypedArray()
        serviceInfo = info
    }

    private fun observeAiAppWindow(event: AccessibilityEvent, packageName: String?) {
        val ai = Core.ports.ambientAiApp ?: return
        if (!observingAiAppWindows || !Core.prefs.aiAppWindowEventsEnabled()) return
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!aiScreenState.isInteractive() || keyguard?.isKeyguardLocked != false) {
            ai.clear()
            return
        }
        if (packageName == null) return
        val inputMethodPackage = if (ai.app != null) {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        } else {
            null
        }
        val windowClass = if (packageName == GOOGLE_APP_PACKAGE) event.className else null
        ai.onWindow(packageName, inputMethodPackage, windowClass)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val desc = "action=${event.action} keyCode=${event.keyCode} scanCode=${event.scanCode} " +
            "repeat=${event.repeatCount} device=${event.deviceId}"
        if (event.scanCode !in KNOWN_SCAN_CODES) {
            DebugLog.d(C, "key ignored (scanCode not in ${KNOWN_SCAN_CODES.contentToString()}): $desc")
            return super.onKeyEvent(event)
        }
        if (!PrefKeys.capturesEssentialKey(Core.prefs)) {
            DebugLog.i(C, "essential key PASS-THROUGH: $desc")
            return super.onKeyEvent(event)
        }

        // A game that asked for the key gets every press itself, and two long presses leave it.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && Core.screenManager.keyCaptured()) {
            vibrate()
            Core.prefs.putLong(PrefKeys.SERVICE_HEARTBEAT, System.currentTimeMillis())
            lastConsumedPressAt = SystemClock.uptimeMillis()
            capturedPress = true
            captured.down()
            mainHandler.removeCallbacks(longPress)
            mainHandler.postDelayed(longPress, CapturedKey.LONG_PRESS_MS)
            return true
        }
        if (capturedPress) {
            if (event.action == KeyEvent.ACTION_UP) {
                capturedPress = false
                mainHandler.removeCallbacks(longPress)
                if (captured.up() == CapturedKey.Outcome.TOY_PRESS) Core.router.capturedPress()
            }
            return true       // repeats and the release are ours too
        }

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            vibrate()
            Core.prefs.putLong(PrefKeys.SERVICE_HEARTBEAT, System.currentTimeMillis())
            lastConsumedPressAt = SystemClock.uptimeMillis()
            val pressNumber = counter.onPress(SystemClock.uptimeMillis())
            DebugLog.i(C, "essential key DOWN consumed: press #$pressNumber in burst ($desc)")
            if (pressNumber == 1) Core.router.firstPress()
            restartClickWindow()
        } else {
            DebugLog.d(C, "essential key consumed (up/repeat): $desc")
        }
        // An unconsumed UP still triggers Essential Space, so consume UP and repeats too.
        return true
    }

    private val captured = CapturedKey()
    private var capturedPress = false

    /** Runs when the key has been held long enough to count as a long press. */
    private val longPress = Runnable {
        when (captured.held(SystemClock.uptimeMillis())) {
            CapturedKey.Outcome.EXIT -> { vibrate(strong = true); Core.router.capturedExit() }
            else -> vibrate(strong = true)       // the first long press: you were heard, hold again to leave
        }
    }

    private fun restartClickWindow() {
        expiry?.let(mainHandler::removeCallbacks)
        val closeWindow = Runnable {
            expiry = null
            val clicks = counter.finish()
            DebugLog.i(C, "click window closed: $clicks click(s) -> routing")
            Core.router.execute(clicks)
        }
        expiry = closeWindow
        mainHandler.postDelayed(closeWindow, ClickCounter.WINDOW_MS)
    }

    // Some firmware starts Essential Space at input queueing, before the key filter runs,
    // so consuming the key cannot stop it. Dismiss the window it opens instead.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || !PrefKeys.wantsAccessibility(Core.prefs)) return
        val pkg = event.packageName?.toString()
        observeAiAppWindow(event, pkg)
        if (pkg == null || pkg !in ESSENTIAL_PACKAGES) return
        val sincePress = SystemClock.uptimeMillis() - lastConsumedPressAt
        DebugLog.i(C, "$pkg window appeared ${sincePress} ms after last consumed press")
        if (!PrefKeys.capturesEssentialKey(Core.prefs)) return
        if (lastConsumedPressAt == 0L || sincePress > LEAK_WINDOW_MS) {
            DebugLog.d(C, "not correlated with a consumed press; leaving it alone")
            return
        }
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        if (Core.prefs.getBoolean(PrefKeys.KEY_ACTION_TOASTS, PrefKeys.KEY_ACTION_TOASTS_DEF)) {
            mainHandler.post {
                Toast.makeText(this, R.string.key_action_dismissed_essential, Toast.LENGTH_SHORT).show()
            }
        }
        val triggeringPress = lastConsumedPressAt
        mainHandler.postDelayed({
            if (triggeringPress != lastConsumedPressAt || !PrefKeys.capturesEssentialKey(Core.prefs)) return@postDelayed
            val action = if (locked) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK
            DebugLog.i(C, "dismissing $pkg leak via ${if (locked) "HOME" else "BACK"}")
            performGlobalAction(action)
        }, DISMISS_DELAY_MS)
    }

    private fun vibrate(strong: Boolean = false) {
        try {
            val vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
            if (strong) {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
                return
            }
            val clickSupported = vibrator.areAllEffectsSupported(VibrationEffect.EFFECT_CLICK) ==
                android.os.Vibrator.VIBRATION_EFFECT_SUPPORT_YES
            val effect = if (clickSupported) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            } else {
                VibrationEffect.createOneShot(FALLBACK_BUZZ_MS, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            vibrator.vibrate(effect)
        } catch (e: Exception) {
            DebugLog.w(C, "vibrate failed: ${e.message}")
        }
    }

    override fun onInterrupt() {
        Core.ports.ambientAiApp?.clear()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        DebugLog.w(C, "onUnbind (service disabled or system rebinding)")
        Core.router.onAction = null
        stopObservingAiAppWindows()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopObservingAiAppWindows()
        super.onDestroy()
    }

    private fun stopObservingAiAppWindows() {
        observingAiAppWindows = false
        aiScreenState.stop()
        Core.prefs.removeChangeListener(onServicePrefsChanged)
        cancelKeyGesture()
        Core.ports.ambientAiApp?.clear()
    }

    companion object {
        private const val C = "KeySvc"

        // The key is unmapped, so it arrives as KEYCODE_UNKNOWN and only the scan code
        // identifies it: 250 on the Phone (4a) Pro, 304 on earlier revisions.
        private const val SCAN_CODE_4A_PRO = 250
        private const val SCAN_CODE_LEGACY = 304
        val KNOWN_SCAN_CODES = intArrayOf(SCAN_CODE_4A_PRO, SCAN_CODE_LEGACY)

        // Keep in sync with android:packageNames in accessibility_service_config.xml.
        val ESSENTIAL_PACKAGES = setOf(
            "com.nothing.ntessentialspace",
            "com.nothing.ntessentialrecorder",
        )

        const val LEAK_WINDOW_MS = 3000L
        private const val DISMISS_DELAY_MS = 150L
        private const val FALLBACK_BUZZ_MS = 50L
    }
}
