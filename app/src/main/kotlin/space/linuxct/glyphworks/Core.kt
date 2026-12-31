package space.linuxct.glyphworks

import android.app.AlarmManager
import android.content.Context
import android.widget.Toast
import com.nothing.ketchum.Common
import space.linuxct.glyphworks.audio.AndroidMediaControl
import space.linuxct.glyphworks.audio.AudioVisualizerEngine
import space.linuxct.glyphworks.ui.installOptionalHooks
import space.linuxct.glyphworks.review.createReviewUsageRecorder
import space.linuxct.glyphworks.core.AndroidRenderScheduler
import space.linuxct.glyphworks.core.AutoBrightness
import space.linuxct.glyphworks.core.FeedCatalog
import space.linuxct.glyphworks.core.FeedEntry
import space.linuxct.glyphworks.core.FeedIds
import space.linuxct.glyphworks.core.FeedKind
import space.linuxct.glyphworks.core.FeedScreens
import space.linuxct.glyphworks.core.DebugLog
import space.linuxct.glyphworks.core.Events
import space.linuxct.glyphworks.core.GlyphLink
import space.linuxct.glyphworks.core.Ports
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.resolveLucent
import space.linuxct.glyphworks.core.runsLucentOs
import space.linuxct.glyphworks.core.Prefs
import space.linuxct.glyphworks.core.PrefsMigration
import space.linuxct.glyphworks.core.ScreenManager
import space.linuxct.glyphworks.core.SessionArbiter
import space.linuxct.glyphworks.core.ambient.AmbientAiAppState
import space.linuxct.glyphworks.designs.AndroidDesignPort
import space.linuxct.glyphworks.designs.DesignStore
import space.linuxct.glyphworks.key.KeyActionRouter
import space.linuxct.glyphworks.notifications.AndroidPlayback
import space.linuxct.glyphworks.screens.CustomScreen
import space.linuxct.glyphworks.screens.PortToyData
import space.linuxct.glyphworks.toyengine.LiveToyData
import space.linuxct.glyphworks.toyengine.ToyAccess
import space.linuxct.glyphworks.toyengine.ToyActivation
import space.linuxct.glyphworks.toyengine.ToyStore
import space.linuxct.glyphworks.toyengine.forApp
import space.linuxct.glyphworks.screens.ScreenRegistry
import space.linuxct.glyphworks.sensors.CompassSensor
import space.linuxct.glyphworks.sensors.InclineSensor
import space.linuxct.glyphworks.sensors.LightSensor
import space.linuxct.glyphworks.sensors.ShakeDetector
import space.linuxct.glyphworks.sensors.TiltSensor
import space.linuxct.glyphworks.toy.AndroidTimerSignal
import space.linuxct.glyphworks.util.AndroidConnectivityPort
import space.linuxct.glyphworks.util.AndroidLocationPort
import space.linuxct.glyphworks.util.AndroidPrefs
import space.linuxct.glyphworks.util.AndroidPhoneStatusPort
import space.linuxct.glyphworks.util.BatteryReader
import space.linuxct.glyphworks.util.JavaRandomPort
import space.linuxct.glyphworks.util.ScreenStateWatcher
import space.linuxct.glyphworks.util.SystemClockPort
import space.linuxct.glyphworks.util.TrafficSpeedPort
import space.linuxct.glyphworks.util.systemPlaybackColumns
import space.linuxct.glyphworks.core.WeatherPrefs
import space.linuxct.glyphworks.notifications.NotificationSource
import space.linuxct.glyphworks.weather.AndroidWeatherPort

/**
 * The process-wide object graph, shared by the services and the UI. [init] is safe to call
 * from anywhere, more than once, and during Direct Boot.
 */
object Core {

    @Volatile
    private var built = false

    lateinit var prefs: Prefs
        private set

    lateinit var designStore: DesignStore
        private set

    lateinit var toyStore: ToyStore
        private set
    internal lateinit var liveToyData: LiveToyData
        private set
    internal lateinit var toyActivation: ToyActivation
        private set

    /** Which toys and designs have their own place in the feed. Never null, so UI can read it freely. */
    val feed = FeedCatalog()
    private lateinit var feedScreens: FeedScreens

    lateinit var glyphLink: GlyphLink
        private set
    lateinit var scheduler: AndroidRenderScheduler
        private set
    lateinit var ports: Ports
        private set
    lateinit var screenManager: ScreenManager
        private set
    lateinit var arbiter: SessionArbiter
        private set
    lateinit var shake: ShakeDetector
        private set
    lateinit var autoBrightness: AutoBrightness
        private set
    lateinit var screenState: ScreenStateWatcher
        private set
    lateinit var audio: AudioVisualizerEngine
        private set
    lateinit var router: KeyActionRouter
        private set
    lateinit var weather: AndroidWeatherPort
        private set
    internal lateinit var phoneStatus: AndroidPhoneStatusPort
        private set

    @Synchronized
    fun init(context: Context) {
        if (built) return
        val app = context.applicationContext

        installLogcatSink()
        DebugLog.i("Core", "init on ${android.os.Build.MODEL} (matrix=${Common.getDeviceMatrixLength()})")

        prefs = AndroidPrefs(app)
        if (PrefsMigration.run(prefs)) DebugLog.i("Core", "prefs migrated to v${PrefKeys.PREFS_VERSION_CURRENT}")
        val lucent = resolveLucent(prefs, runsLucentOs(android.os.Build.DISPLAY))
        DebugLog.i("Core", "build ${android.os.Build.DISPLAY} -> lucent=$lucent")
        armToyProbe()
        designStore = DesignStore(app)
        glyphLink = GlyphLink(app, onFrameDisplayed = createReviewUsageRecorder(app, prefs))
        scheduler = AndroidRenderScheduler(checkNotNull(app.getSystemService(AlarmManager::class.java)))
        shake = ShakeDetector(app)
        audio = AudioVisualizerEngine(app, prefs)

        weather = AndroidWeatherPort(app, prefs)
        phoneStatus = AndroidPhoneStatusPort(app)
        liveToyData = LiveToyData(app, prefs) { keys -> PortToyData.previewSampler(ports, keys) }
        ports = Ports(
            clock = SystemClockPort(),
            random = JavaRandomPort(),
            battery = BatteryReader(app),
            speed = TrafficSpeedPort(),
            spectrum = audio,
            azimuth = CompassSensor(app),
            shake = shake,
            tilt = TiltSensor(app),
            incline = InclineSensor(app),
            light = LightSensor(app),
            connectivity = AndroidConnectivityPort(app),
            location = AndroidLocationPort(app),
            timer = AndroidTimerSignal(app),
            design = AndroidDesignPort(prefs, designStore),
            notifications = NotificationSource.initialize(app),
            playback = AndroidPlayback,
            mediaControl = AndroidMediaControl(app),
            toyData = liveToyData,
            weather = weather,
            phoneStatus = phoneStatus,
            ambientAiApp = AmbientAiAppState(),
        )

        toyStore = ToyStore.forApp(app)
        toyActivation = ToyActivation(prefs, toyStore::load) {
            // Android forbids starting a dialog over another app. Keep the selection
            // pending and open the review when GlyphWorks comes to the foreground.
            app.mainExecutor.execute { Toast.makeText(app, R.string.toy_data_open, Toast.LENGTH_LONG).show() }
        }
        toyStore.addDeletionListener { id ->
            toyActivation.pending.value?.takeIf { it.entry.id == id }?.let(toyActivation::dismiss)
            ToyAccess.revoke(prefs, id)
        }
        installOptionalHooks(app, designStore, toyStore)
        feedScreens = FeedScreens(
            toys = { id -> toyStore.load(id)?.toy },
            designs = { id -> designStore.load(id) },
        )
        // A fixed set of screens plus whatever the person has added to the feed, which changes
        // while the session runs. The feed's screens are kept per id, so a running one stays put.
        val builtIn = ScreenRegistry.create(playbackSystemFont = ::systemPlaybackColumns)
        // The toy being played without being added is a screen too, but not part of the rotation.
        fun feedAll() = feedScreens.screensFor(
            feed.entries + listOfNotNull(feed.playing?.takeIf { p -> feed.entries.none { it.id == p.id } }),
        )
        screenManager = ScreenManager(
            screens = { builtIn + feedAll().filter { s -> feed.entries.any { it.id == s.id } } },
            extraScreens = { feedAll().filter { s -> feed.entries.none { it.id == s.id } } },
            prefs = prefs,
            ports = ports,
            scheduler = scheduler,
            size = glyphLink.size,
            canSelect = toyActivation::canSelect,
        ) { frame -> arbiter.pushFrame(frame) }

        autoBrightness = AutoBrightness(prefs, ports.light, scheduler) {
            screenManager.reapplyBrightness()
        }
        screenState = ScreenStateWatcher(app) { on -> autoBrightness.setScreenOn(on) }

        arbiter = SessionArbiter(
            glyphLink.isSupported, { first -> glyphLink.acquire("session", first) }, scheduler, screenManager, prefs,
        ) { running ->
            if (running) {
                shake.start()
                screenState.start()
                autoBrightness.start()
            } else {
                autoBrightness.stop()
                screenState.stop()
                shake.stop()
            }
        }

        router = KeyActionRouter(arbiter, screenManager, scheduler, prefs)

        shake.onShake = {
            scheduler.run { screenManager.dispatchGlyphEvent(Events.SHAKE) }
        }

        prefs.addChangeListener { key ->
            when (key) {
                PrefKeys.MASTER_TOGGLE -> arbiter.revive()
                PrefKeys.TOY_TIMEOUT -> arbiter.onTimeoutChanged()
                PrefKeys.AUTO_BRIGHTNESS -> autoBrightness.onEnabledChanged()
                WeatherPrefs.ENABLED -> weather.onConfigurationChanged()
                PrefKeys.CUSTOM_DESIGN_ID -> scheduler.run {
                    screenManager.onSelectedDesignChanged(CustomScreen.ID)
                }
                else -> if (key.startsWith(PrefKeys.SCREEN_ENABLED_PREFIX)) scheduler.run {
                    if (!prefs.getBoolean(key, true)) {
                        screenManager.onRotationChanged(disabledId = key.removePrefix(PrefKeys.SCREEN_ENABLED_PREFIX))
                    }
                }
            }
        }

        built = true
        refreshFeed()
        glyphLink.onUserUnlocked = { arbiter.revive() }
        arbiter.revive()
    }

    /** A fresh screen for a feed id, for in-app previews; never the one the session is running. */
    fun createFeedScreen(id: String) = feedScreens.create(id)

    /** The feed ids the person has added, in the order they were added. */
    fun feedIds(): List<String> = FeedIds.parse(prefs.getString(PrefKeys.FEED_ITEMS, PrefKeys.FEED_ITEMS_DEF))

    fun isInFeed(feedId: String): Boolean = feedId in feedIds()

    fun setInFeed(feedId: String, inFeed: Boolean) {
        scheduler.run {
            FeedIds.setIncluded(prefs, feedId, inFeed)
            reloadFeed(refreshContent = false)
        }
    }

    /**
     * Re-reads the stores for what is in the feed: names, and which toys and designs still exist.
     * Reading files is allowed on the render thread (`onActivate` already does it), so it all
     * happens there, in order with whatever the caller does next. If the toy on the matrix is a
     * feed entry it is restarted, so an edit shows up.
     */
    fun refreshFeed() = scheduler.run { reloadFeed(refreshContent = true) }

    private fun reloadFeed(refreshContent: Boolean) {
        feed.update(feedIds().mapNotNull(::feedEntry))
        // A promoted play-once card now belongs only to the rotation.
        feed.playing?.let { p ->
            if (feed.entries.any { it.id == p.id } || screenManager.currentScreen().id != p.id || feedEntry(p.id) == null) feed.playing = null
        }
        screenManager.onRotationChanged(refreshContent = refreshContent)
    }

    private fun feedEntry(id: String): FeedEntry? = when (FeedIds.kindOf(id)) {
        FeedKind.TOY -> toyStore.load(FeedIds.rawId(id))?.let { FeedEntry(id, it.name.ifBlank { "Toy" }, FeedKind.TOY) }
        FeedKind.DESIGN -> designStore.load(FeedIds.rawId(id))?.let { FeedEntry(id, it.name.ifBlank { "Design" }, FeedKind.DESIGN) }
        null -> null
    }

    /**
     * Plays a toy or design on the matrix right now without adding it to the feed. It stays until
     * the next change of toy, and then it is gone from the rotation like it never was in it.
     */
    fun playNow(feedId: String) {
        scheduler.run {
            val entry = feedEntry(feedId) ?: return@run
            if (feed.entries.none { it.id == feedId }) feed.playing = entry
            screenManager.play(feedId)
        }
    }

    private fun installLogcatSink() {
        DebugLog.sink = { level, component, message ->
            val line = "[$component] $message"
            when (level) {
                DebugLog.Level.DEBUG -> android.util.Log.d(DebugLog.TAG, line)
                DebugLog.Level.INFO -> android.util.Log.i(DebugLog.TAG, line)
                DebugLog.Level.WARN -> android.util.Log.w(DebugLog.TAG, line)
            }
        }
    }

    /**
     * Nothing OS will not bind a freshly installed toy until this process has restarted once,
     * so the always-on-toy check may not believe a negative before then.
     */
    private fun armToyProbe() {
        if (prefs.getBoolean(PrefKeys.TOY_PROBE_ARMED, PrefKeys.TOY_PROBE_ARMED_DEF)) return
        val alreadyBound = prefs.getLong(PrefKeys.TOY_LAST_BOUND, PrefKeys.TOY_LAST_BOUND_DEF) > 0L
        val seenOnce = prefs.getBoolean(PrefKeys.TOY_PROBE_SEEN_ONCE, PrefKeys.TOY_PROBE_SEEN_ONCE_DEF)
        when {
            alreadyBound || seenOnce -> {
                prefs.putBoolean(PrefKeys.TOY_PROBE_ARMED, true)
                DebugLog.i("Core", "toy probe armed (bound=$alreadyBound seenOnce=$seenOnce)")
            }
            else -> {
                prefs.putBoolean(PrefKeys.TOY_PROBE_SEEN_ONCE, true)
                DebugLog.i("Core", "toy probe not armed yet: first process since install")
            }
        }
    }
}
