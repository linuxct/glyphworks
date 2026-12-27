package space.linuxct.glyphworks.key

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.FakeAzimuth
import space.linuxct.glyphworks.FakeBattery
import space.linuxct.glyphworks.FakeClock
import space.linuxct.glyphworks.FakeConnectivity
import space.linuxct.glyphworks.FakeDesignPort
import space.linuxct.glyphworks.FakeIncline
import space.linuxct.glyphworks.FakeLight
import space.linuxct.glyphworks.FakeLocation
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.FakeRandom
import space.linuxct.glyphworks.FakeScheduler
import space.linuxct.glyphworks.FakeShake
import space.linuxct.glyphworks.FakeSpectrum
import space.linuxct.glyphworks.FakeSpeed
import space.linuxct.glyphworks.FakeTimer
import space.linuxct.glyphworks.FakeTilt
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.Events
import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.MatrixLease
import space.linuxct.glyphworks.core.Ports
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.core.RenderScheduler
import space.linuxct.glyphworks.core.ScreenContext
import space.linuxct.glyphworks.core.ScreenManager
import space.linuxct.glyphworks.core.SessionArbiter
import space.linuxct.glyphworks.core.SessionControl
import space.linuxct.glyphworks.screens.ambient.AmbientScreen
import space.linuxct.glyphworks.screens.ambient.BackgroundRenderers

private class RouterProbe(override val id: String) : GlyphScreen {
    override val interactive = true
    override var instantAction = false
    override var capturesKey = false
    var activations = 0
    val events = mutableListOf<String>()
    private var ctx: ScreenContext? = null

    override fun onActivate(ctx: ScreenContext) {
        this.ctx = ctx
        activations++
        val f = IntArray(ctx.size * ctx.size)
        f[0] = 1000
        ctx.pushFrame(f)
    }

    override fun onDeactivate() { ctx = null }
    override fun onEvent(event: String) { events += event }
}

private class FakeSessionControl(var shouldRun: Boolean = true) : SessionControl {
    var reviveCount = 0
    override fun onInteraction(): Boolean {
        if (!shouldRun) reviveCount++
        return shouldRun
    }
}

private const val SINGLE_PRESS = 1
private const val DOUBLE_PRESS = 2
private const val TRIPLE_PRESS = 3

class KeyActionRouterTest {
    private val clock = FakeClock()
    private val prefs = FakePrefs()
    private val scheduler = FakeScheduler(clock)
    private val ports = Ports(
        clock, FakeRandom(), FakeBattery(), FakeSpeed(), FakeSpectrum(),
        FakeAzimuth(), FakeShake(), FakeTilt(), FakeIncline(), FakeLight(), FakeConnectivity(),
        FakeLocation(), FakeTimer(), FakeDesignPort(),
    )
    private val output = mutableListOf<IntArray>()

    private val ambient = RouterProbe("ambient")
    private val clockScreen = RouterProbe("clock")
    private val dice = RouterProbe("dice")

    private val screenManager = ScreenManager(
        listOf(ambient, clockScreen, dice), prefs, ports, scheduler, 13,
    ) { output += it.copyOf() }

    private val arbiter = FakeSessionControl()

    private fun routerFor(menuMode: Boolean, dispatch: RenderScheduler = scheduler): KeyActionRouter {
        prefs.putString(PrefKeys.SCREEN_ORDER, "ambient,clock,dice")
        prefs.putBoolean(PrefKeys.MENU_MODE_ENABLED, menuMode)
        screenManager.startSession()
        return KeyActionRouter(arbiter, screenManager, dispatch, prefs)
    }

    private fun persisted() = prefs.getString(PrefKeys.CURRENT_SCREEN, PrefKeys.CURRENT_SCREEN_DEF)

    private class QueuedDispatcher(scheduler: RenderScheduler) : RenderScheduler by scheduler {
        private val queued = ArrayDeque<() -> Unit>()
        override fun run(action: () -> Unit) { queued.addLast(action) }
        fun drain() { while (queued.isNotEmpty()) queued.removeFirst()() }
    }

    private fun allowCommands(allow: Boolean = true) = prefs.putBoolean(PrefKeys.EXTERNAL_CONTROL_ENABLED, allow)

    private fun KeyActionRouter.command(command: ToyCommand) = executeCommand(command) {}

    @Test
    fun `next always persists the successor of the displayed toy and leaves the picker`() {
        allowCommands()
        for (menuMode in listOf(false, true)) {
            val router = routerFor(menuMode)
            router.command(ToyCommand.NEXT_TOY)
            assertFalse(screenManager.inMenu)
            assertEquals("clock", persisted())
            router.command(ToyCommand.OPEN_TOY_MENU)
            router.command(ToyCommand.TOY_ACTION)
            assertTrue(screenManager.inMenu)
            assertEquals("dice", screenManager.currentScreen().id)
            assertEquals("clock", persisted())
            router.command(ToyCommand.NEXT_TOY)
            assertFalse(screenManager.inMenu)
            scheduler.advanceTime(6_000)
            assertEquals("ambient", persisted())
        }
    }

    @Test
    fun `an externally opened picker on a capturing game supports classic single and double`() {
        val router = routerFor(menuMode = false)
        allowCommands()
        ambient.instantAction = true
        ambient.capturesKey = true
        assertTrue(screenManager.keyCaptured())
        router.command(ToyCommand.OPEN_TOY_MENU)
        assertFalse(screenManager.keyCaptured())
        // A game hold begun before the picker opened must not navigate away on timeout.
        router.capturedExit()
        assertTrue(screenManager.inMenu)
        router.firstPress()
        router.execute(SINGLE_PRESS)
        assertTrue(ambient.events.isEmpty())
        assertEquals("clock", screenManager.currentScreen().id)
        assertEquals("ambient", persisted())
        router.execute(DOUBLE_PRESS)
        assertFalse(screenManager.inMenu)
        assertEquals("clock", persisted())
    }

    @Test
    fun `captured release and glyph button advance highlights even without menu mode`() {
        val router = routerFor(menuMode = false)
        allowCommands()
        router.command(ToyCommand.OPEN_TOY_MENU)
        router.capturedPress()
        assertEquals("clock", screenManager.currentScreen().id)
        router.glyphButtonChange()
        assertEquals("dice", screenManager.currentScreen().id)
        screenManager.dispatchGlyphEvent(Events.CHANGE)
        assertTrue(dice.events.isEmpty())
        assertEquals("ambient", persisted())
    }

    @Test
    fun `default command returns to first enabled toy in user order and cancels picker timeout`() {
        val router = routerFor(menuMode = false)
        allowCommands()
        prefs.putString(PrefKeys.SCREEN_ORDER, "dice,clock,ambient")
        prefs.putBoolean(PrefKeys.screenEnabled("dice"), false)
        router.command(ToyCommand.OPEN_TOY_MENU)
        router.command(ToyCommand.RETURN_TO_DEFAULT)
        assertFalse(screenManager.inMenu)
        scheduler.advanceTime(6_000)
        assertEquals("clock", persisted())
    }

    @Test
    fun `an external single does not steal or duplicate an already pending instant press`() {
        val queue = QueuedDispatcher(scheduler)
        val router = routerFor(false, queue)
        allowCommands()
        ambient.instantAction = true
        router.firstPress()
        router.command(ToyCommand.TOY_ACTION)
        queue.drain()
        assertEquals(listOf(Events.CHANGE, Events.CHANGE), ambient.events)
        router.execute(SINGLE_PRESS)
        queue.drain()
        assertEquals(listOf(Events.CHANGE, Events.CHANGE), ambient.events)
    }

    @Test
    fun `a backed up render thread still sends exactly one event per instant press`() {
        val queue = QueuedDispatcher(scheduler)
        val router = routerFor(false, queue)
        ambient.instantAction = true
        router.firstPress()
        router.execute(SINGLE_PRESS)
        queue.drain()
        assertEquals(listOf(Events.CHANGE), ambient.events)
    }

    @Test
    fun `cancelled physical burst does not suppress the next resolved single`() {
        val queue = QueuedDispatcher(scheduler)
        val router = routerFor(false, queue)
        ambient.instantAction = true
        router.firstPress()
        router.cancelPendingPress()
        queue.drain()
        assertEquals(listOf(Events.CHANGE), ambient.events)
        ambient.instantAction = false
        router.firstPress()
        router.execute(SINGLE_PRESS)
        queue.drain()
        assertEquals(listOf(Events.CHANGE, Events.CHANGE), ambient.events)
    }

    @Test
    fun `revoking control drops queued commands and still finishes each delivery`() {
        val queue = QueuedDispatcher(scheduler)
        val router = routerFor(false, queue)
        allowCommands()
        var finished = 0
        for (command in ToyCommand.entries) router.executeCommand(command) { finished++ }
        allowCommands(false)
        queue.drain()
        assertEquals(ToyCommand.entries.size, finished)
        assertEquals(0, clockScreen.activations)
        assertTrue(ambient.events.isEmpty())
        assertFalse(screenManager.inMenu)
        assertEquals("ambient", persisted())
    }

    @Test
    fun `commands leave editor preview frames selection and activation untouched`() {
        val router = routerFor(menuMode = false)
        allowCommands()
        screenManager.selectScreen("clock")
        screenManager.beginLivePreview()
        screenManager.pushLivePreview(IntArray(13 * 13) { 37 })
        val frames = output.size
        for (command in ToyCommand.entries) router.command(command)
        assertTrue(screenManager.livePreviewActive)
        assertFalse(screenManager.inMenu)
        assertEquals("clock", persisted())
        assertEquals(frames, output.size)
        assertEquals(0, dice.activations)
        assertEquals(1, clockScreen.activations)
    }

    @Test
    fun `commands wake without acting and never override manual off`() {
        prefs.putInt(PrefKeys.TOY_TIMEOUT, 10)
        allowCommands()
        val session = SessionArbiter(true, { object : MatrixLease {
            override fun pushFrame(frame: IntArray) = Unit
            override fun release(immediate: Boolean) = Unit
        } }, scheduler, screenManager, prefs)
        val router = KeyActionRouter(session, screenManager, scheduler, prefs)
        session.setToyBound(true)
        scheduler.advanceTime(31_000)
        assertFalse(screenManager.sessionLive)
        router.command(ToyCommand.NEXT_TOY)
        assertTrue(screenManager.sessionLive)
        assertEquals("ambient", persisted())
        router.command(ToyCommand.NEXT_TOY)
        assertEquals("clock", persisted())
        prefs.putInt(PrefKeys.TOY_TIMEOUT, PrefKeys.TOY_MANUALLY_OFF)
        session.onTimeoutChanged()
        router.command(ToyCommand.RETURN_TO_DEFAULT)
        assertFalse(screenManager.sessionLive)
        assertEquals("clock", persisted())
    }

    @Test
    fun `classic single press dispatches glyph change to the active toy`() {
        val router = routerFor(menuMode = false)
        router.execute(SINGLE_PRESS)
        assertEquals(listOf(Events.CHANGE), ambient.events)
        assertFalse(screenManager.inMenu)
    }

    @Test
    fun `classic double press cycles to the next toy`() {
        val router = routerFor(menuMode = false)
        router.execute(DOUBLE_PRESS)
        assertEquals("clock", persisted())
        assertFalse(screenManager.inMenu)
    }

    @Test
    fun `classic triple press jumps home`() {
        val router = routerFor(menuMode = false)
        router.execute(DOUBLE_PRESS)
        router.execute(TRIPLE_PRESS)
        assertEquals("ambient", persisted())
    }

    @Test
    fun `menu mode double press opens the blinking selector instead of cycling`() {
        val router = routerFor(menuMode = true)
        router.execute(DOUBLE_PRESS)
        assertTrue(screenManager.inMenu)
        assertEquals("ambient", persisted())
    }

    @Test
    fun `menu mode single press inside the menu cycles the preview without persisting`() {
        val router = routerFor(menuMode = true)
        router.execute(DOUBLE_PRESS)
        router.execute(SINGLE_PRESS)
        assertTrue(screenManager.inMenu)
        assertEquals(1, clockScreen.activations)
        assertEquals("ambient", persisted())
    }

    @Test
    fun `menu mode double press inside the menu commits the preview`() {
        val router = routerFor(menuMode = true)
        router.execute(DOUBLE_PRESS)
        router.execute(SINGLE_PRESS)
        router.execute(DOUBLE_PRESS)
        assertFalse(screenManager.inMenu)
        assertEquals("clock", persisted())
    }

    @Test
    fun `menu mode triple press inside the menu exits to ambient`() {
        val router = routerFor(menuMode = true)
        router.execute(DOUBLE_PRESS)
        router.execute(SINGLE_PRESS)
        router.execute(TRIPLE_PRESS)
        assertFalse(screenManager.inMenu)
        assertEquals("ambient", persisted())
    }

    @Test
    fun `glyph button cycles the preview in the menu and dispatches change outside it`() {
        val router = routerFor(menuMode = true)
        router.glyphButtonChange()
        assertEquals(listOf(Events.CHANGE), ambient.events)
        router.execute(DOUBLE_PRESS)
        router.glyphButtonChange()
        assertTrue(screenManager.inMenu)
        assertEquals(1, clockScreen.activations)
    }

    @Test
    fun `no session owner revives and swallows the action`() {
        val router = routerFor(menuMode = false)
        arbiter.shouldRun = false
        ambient.events.clear()
        router.execute(SINGLE_PRESS)
        assertEquals(1, arbiter.reviveCount)
        assertTrue(ambient.events.isEmpty())
    }

    @Test
    fun `real Ambient cycles through both key paths without consuming multi press navigation`() {
        for (menuMode in listOf(false, true)) {
            val h = TestHarness()
            h.prefs.putString(PrefKeys.AMBIENT_BACKGROUNDS, "text_clock,connection")
            h.prefs.putString(PrefKeys.SCREEN_ORDER, "ambient,clock")
            h.prefs.putBoolean(PrefKeys.MENU_MODE_ENABLED, menuMode)
            val ambientScreen = AmbientScreen()
            val otherScreen = RouterProbe("clock")
            val manager = h.manager(listOf(ambientScreen, otherScreen))
            manager.startSession()
            val router = KeyActionRouter(FakeSessionControl(), manager, h.scheduler, h.prefs)
            val initial = h.output.last()

            router.firstPress()
            assertTrue(h.output.last().contentEquals(initial))
            router.execute(SINGLE_PRESS)
            val connection = h.output.last()
            assertTrue(connection.contentEquals(BackgroundRenderers.create("connection").render(h.context, h.clock.now)))
            router.glyphButtonChange()
            assertTrue(h.output.last().contentEquals(initial))

            router.firstPress()
            router.execute(DOUBLE_PRESS)
            if (menuMode) {
                assertTrue(manager.inMenu)
                assertEquals("ambient", manager.currentScreen().id)
                router.glyphButtonChange()
                assertEquals("clock", manager.currentScreen().id)
                router.execute(DOUBLE_PRESS)
                assertFalse(manager.inMenu)
            }
            assertEquals("clock", manager.currentScreen().id)
            router.execute(TRIPLE_PRESS)
            assertEquals("ambient", manager.currentScreen().id)
            assertTrue(h.output.last().contentEquals(initial))
        }
    }
}
