package space.linuxct.glyphworks.core

/** The toy carousel. Call every method on the scheduler thread. */
class ScreenManager(
    /** Read on every use: the toy feed grows and shrinks while the session runs. */
    private val screens: () -> List<GlyphScreen>,
    private val prefs: Prefs,
    private val ports: Ports,
    private val scheduler: RenderScheduler,
    private val size: Int,
    /** Screens that can be shown on request but are not part of the rotation (a toy being played, not added). */
    private val extraScreens: () -> List<GlyphScreen> = { emptyList() },
    private val canSelect: (id: String, once: Boolean) -> Boolean = { _, _ -> true },
    private val output: (IntArray) -> Unit,
) {
    constructor(
        allScreens: List<GlyphScreen>,
        prefs: Prefs,
        ports: Ports,
        scheduler: RenderScheduler,
        size: Int,
        output: (IntArray) -> Unit,
    ) : this({ allScreens }, prefs, ports, scheduler, size, output = output)

    private val rotation: List<GlyphScreen> get() = screens()
    private val allScreens: List<GlyphScreen> get() = rotation + extraScreens()

    @Volatile
    var sessionLive = false
        private set

    @Volatile // keyCaptured() is also read on the accessibility thread.
    var inMenu = false
        private set

    // `@Volatile` because `TimerAlarmReceiver` reads this from a binder thread and pushes to
    // `GlyphLink` itself. Writes stay on the scheduler thread.
    @Volatile
    var livePreviewActive = false
        private set

    private var transientId: String? = null
    private var skippedId: String? = null
    @Volatile
    private var activeScreen: GlyphScreen? = null
    private var lastPushed: IntArray? = null

    private var blinkOn = true
    private var lastContentFrame: IntArray? = null

    // Kept unscaled: scaling an already scaled frame compounds the rounding and would slowly
    // dim the matrix.
    private var lastRawFrame: IntArray? = null
    private val blank = IntArray(size * size)
    private var blink: Cancelable? = null
    private var commitTimer: Cancelable? = null

    private val context: ScreenContext = ScreenContext(size, prefs, ports, scheduler) { frame ->
        if (!sessionLive || livePreviewActive) return@ScreenContext
        val raw = lastRawFrame
        if (raw != null && raw.size == frame.size) frame.copyInto(raw) else lastRawFrame = frame.copyOf()
        val scaled = BrightnessScale.scale(frame, brightness())
        lastContentFrame = scaled
        val blinkedOff = inMenu && !blinkOn
        val toSend = if (blinkedOff) blank else scaled
        val last = lastPushed
        if (last != null && last.contentEquals(toSend)) return@ScreenContext
        lastPushed = toSend.copyOf()
        output(toSend)
    }

    /** True while the screen on the matrix wants every press (see [GlyphScreen.capturesKey]). Any thread. */
    fun keyCaptured(): Boolean = sessionLive && !inMenu && !livePreviewActive && activeScreen?.capturesKey == true

    private fun orderedScreens(): List<GlyphScreen> {
        val all = rotation
        val byId = all.associateBy { it.id }
        return FeedOrdering.arrange(
            saved = prefs.getString(PrefKeys.SCREEN_ORDER, PrefKeys.SCREEN_ORDER_DEF).split(','),
            builtIn = all.filter { !FeedIds.isFeed(it.id) }.map { it.id },
            feed = all.filter { FeedIds.isFeed(it.id) }.map { it.id },
        ).mapNotNull { byId[it] }
    }

    private fun enabled(screen: GlyphScreen) = prefs.getBoolean(PrefKeys.screenEnabled(screen.id), true)

    fun enabledScreens(): List<GlyphScreen> {
        val known = orderedScreens()
        val enabled = known.filter(::enabled)
        return enabled.ifEmpty { known }
    }

    fun currentScreen(): GlyphScreen {
        val screens = enabledScreens()
        transientId?.let { t -> allScreens.firstOrNull { it.id == t }?.let { return it } }
        val id = prefs.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF)
        return screens.firstOrNull { it.id == id } ?: screens.first()
    }

    fun startSession() {
        if (sessionLive) return
        sessionLive = true
        lastPushed = null
        val screen = currentScreen()
        DebugLog.i(C, "session START on '${screen.id}'")
        if (!livePreviewActive) activate(screen)
    }

    fun stopSession() {
        if (!sessionLive) return
        DebugLog.i(C, "session STOP (was '${activeScreen?.id}')")
        exitMenuState()
        deactivate()
        transientId = null
        sessionLive = false
        lastPushed = null
        lastContentFrame = null
        lastRawFrame = null
    }

    fun reapplyBrightness() {
        if (!sessionLive) return
        val raw = lastRawFrame ?: return
        // scale() hands back its input when nothing needs scaling, so copy: otherwise
        // lastContentFrame would alias the reused raw buffer.
        val scaled = BrightnessScale.scale(raw, brightness()).let { if (it === raw) raw.copyOf() else it }
        lastContentFrame = scaled
        val blinkedOff = inMenu && !blinkOn
        if (blinkedOff) return
        lastPushed = scaled.copyOf()
        output(scaled)
    }

    private fun brightness() = prefs.getFloat(PrefKeys.BRIGHTNESS, PrefKeys.BRIGHTNESS_DEF)

    fun beginLivePreview() {
        if (livePreviewActive) return
        DebugLog.i(C, "live preview BEGIN (was '${activeScreen?.id}')")
        exitMenuState()
        livePreviewActive = true
        deactivate()
        // Drop the old frame, or an auto-brightness tick re-pushes the toy over the preview.
        lastRawFrame = null
        lastContentFrame = null
    }

    /** Takes ownership of [frame]. */
    fun pushLivePreview(frame: IntArray) {
        if (!livePreviewActive) return
        val raw = lastRawFrame
        if (raw != null && raw.size == frame.size) frame.copyInto(raw) else lastRawFrame = frame.copyOf()
        val scaled = BrightnessScale.scale(frame, brightness())
        lastContentFrame = scaled
        val last = lastPushed
        if (last != null && last.contentEquals(scaled)) return
        lastPushed = scaled.copyOf()
        output(scaled)
    }

    fun endLivePreview() {
        if (!livePreviewActive) return
        DebugLog.i(C, "live preview END")
        livePreviewActive = false
        lastPushed = null
        lastRawFrame = null
        lastContentFrame = null
        if (sessionLive) forceActivate(currentScreen())
    }

    fun refreshCurrentScreen() {
        if (!sessionLive || livePreviewActive) return
        DebugLog.i(C, "refresh '${currentScreen().id}'")
        forceActivate(currentScreen())
    }

    /** Reconcile the saved and temporary choices separately; play-once need not be the saved toy. */
    internal fun onRotationChanged(disabledId: String? = null, refreshContent: Boolean = false) {
        val ordered = orderedScreens()
        val first = ordered.firstOrNull(::enabled) ?: ordered.first().also {
            // Removing the only enabled custom card must leave a real, enabled choice in both UIs.
            prefs.putBoolean(PrefKeys.screenEnabled(it.id), true)
        }
        val savedId = prefs.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF)
        val saved = ordered.firstOrNull { it.id == savedId && enabled(it) } ?: run {
            // Removing the current toy can also promote a custom toy to the matrix.
            val replacement = if (canSelect(first.id, false)) first else {
                ordered.firstOrNull { enabled(it) && FeedIds.kindOf(it.id) != FeedKind.TOY }
                    ?: ordered.first { !FeedIds.isFeed(it.id) }.also { prefs.putBoolean(PrefKeys.screenEnabled(it.id), true) }
            }
            prefs.putString(PrefKeys.CURRENT_SCREEN, replacement.id)
            replacement
        }
        val temporary = transientId?.let { id ->
            if (id == disabledId) null
            else ordered.firstOrNull { it.id == id } ?: extraScreens().firstOrNull { it.id == id }
        }
        if (transientId != null && temporary == null) {
            exitMenuState()
            transientId = null
        }
        if (!sessionLive || livePreviewActive) return
        val screen = temporary ?: saved
        if (refreshContent && FeedIds.isFeed(screen.id)) forceActivate(screen) else switchTo(screen)
    }

    private var lastSelectedDesignId =
        prefs.getString(PrefKeys.CUSTOM_DESIGN_ID, PrefKeys.CUSTOM_DESIGN_ID_DEF)

    fun onSelectedDesignChanged(designScreenId: String) {
        val selected = prefs.getString(PrefKeys.CUSTOM_DESIGN_ID, PrefKeys.CUSTOM_DESIGN_ID_DEF)
        if (selected == lastSelectedDesignId) return
        lastSelectedDesignId = selected
        // Record the selection first, so it survives even when the design toy is not showing.
        if (currentScreen().id != designScreenId) return
        refreshCurrentScreen()
    }

    fun next() {
        if (sessionLive) persistAndShow(nextEnabled(skippedId))
    }

    fun home() {
        if (sessionLive) persistAndShow(enabledScreens().first())
    }

    private fun nextEnabled(after: String? = null): GlyphScreen {
        val screens = enabledScreens()
        val current = after ?: (activeScreen ?: currentScreen()).id
        val idx = screens.indexOfFirst { it.id == current }
        // From a play-once screen outside the rotation, start at the first enabled toy.
        return screens[(idx + 1) % screens.size]
    }

    private fun persistAndShow(screen: GlyphScreen) {
        val wasInMenu = inMenu
        if (wasInMenu) exitMenuState()
        if (!canSelect(screen.id, false)) {
            // Another press must still let the person move past a blocked card.
            skippedId = screen.id
            if (wasInMenu) {
                transientId = null
                forceActivate(currentScreen())
            }
            return
        }
        skippedId = null
        transientId = null
        prefs.putString(PrefKeys.CURRENT_SCREEN, screen.id)
        // The highlight might have blinked off, even if the carousel has just one toy.
        if (wasInMenu) forceActivate(screen) else switchTo(screen)
    }

    fun dispatchGlyphEvent(event: String) {
        if (!sessionLive) {
            DebugLog.d(C, "event '$event' dropped (session not live)")
            return
        }
        if (event == Events.CHANGE && (inMenu || livePreviewActive)) return
        DebugLog.i(C, "event '$event' -> '${activeScreen?.id}'")
        activeScreen?.onEvent(event)
    }

    fun selectScreen(id: String) {
        val screen = enabledScreens().firstOrNull { it.id == id }
            ?: allScreens.firstOrNull { it.id == id } ?: return
        if (!canSelect(id, false)) return
        skippedId = null
        DebugLog.i(C, "select '${screen.id}'")
        transientId = null
        prefs.putString(PrefKeys.CURRENT_SCREEN, screen.id)
        if (sessionLive && !livePreviewActive) switchTo(screen)
    }

    /** Shows [id] now, whether or not it is in the rotation. The next change of screen leaves it. */
    fun play(id: String) {
        val screen = allScreens.firstOrNull { it.id == id } ?: return
        if (!canSelect(id, true)) return
        skippedId = null
        DebugLog.i(C, "play '${screen.id}'")
        transientId = screen.id
        if (sessionLive && !livePreviewActive) forceActivate(screen)
    }

    fun enterMenu() {
        if (!sessionLive || inMenu) return
        DebugLog.i(C, "menu ENTER on '${currentScreen().id}'")
        inMenu = true
        blinkOn = true
        transientId = currentScreen().id
        startBlink()
        armCommit()
    }

    fun menuNext() {
        if (!inMenu) return
        val nextScreen = nextEnabled()
        DebugLog.i(C, "menu NEXT -> '${nextScreen.id}'")
        transientId = nextScreen.id
        switchTo(nextScreen)
        armCommit()
    }

    fun commitMenu() {
        if (!inMenu) return
        val screen = currentScreen()
        DebugLog.i(C, "menu COMMIT '${screen.id}'")
        persistAndShow(screen)
    }

    private fun startBlink() {
        blink?.cancel()
        scheduleBlink()
    }

    private fun scheduleBlink() {
        val delay = if (blinkOn) BLINK_ON_MS else BLINK_OFF_MS
        blink = scheduler.postDelayed(delay) {
            if (!inMenu) return@postDelayed
            blinkOn = !blinkOn
            val frame = if (blinkOn) lastContentFrame else blank
            if (frame != null) {
                lastPushed = frame.copyOf()
                output(frame)
            }
            scheduleBlink()
        }
    }

    private fun armCommit() {
        commitTimer?.cancel()
        commitTimer = scheduler.postDelayed(MENU_TIMEOUT_MS) { commitMenu() }
    }

    private fun exitMenuState() {
        blink?.cancel(); blink = null
        commitTimer?.cancel(); commitTimer = null
        inMenu = false
        blinkOn = true
    }

    private fun switchTo(screen: GlyphScreen) {
        if (activeScreen === screen) return
        deactivate()
        activate(screen)
    }

    private fun forceActivate(screen: GlyphScreen) {
        deactivate()
        activate(screen)
    }

    private fun activate(screen: GlyphScreen) {
        activeScreen = screen
        screen.onActivate(context)
    }

    private fun deactivate() {
        scheduler.clearTicker()
        activeScreen?.onDeactivate()
        activeScreen = null
    }

    private companion object {
        const val C = "Screens"
        const val MENU_TIMEOUT_MS = 5000L
        const val BLINK_ON_MS = 450L
        const val BLINK_OFF_MS = 300L
    }
}
