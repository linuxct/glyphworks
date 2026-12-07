package space.linuxct.glyphworks.screens

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.*
import kotlin.random.Random

/**
 * However the feed grows, shrinks, plays and cycles, the matrix has one owner at a time: exactly one
 * screen is active while a session runs, and none after it stops. "Two toys at once" would show up
 * here as a double activation.
 */
class ScreenManagerInvariantTest {
    private class Counter { var active = 0; var activations = 0 }

    private class Probe(override val id: String, private val counter: Counter) : GlyphScreen {
        override val interactive = true
        var isActive = false
        private var ctx: ScreenContext? = null
        override fun onActivate(ctx: ScreenContext) {
            check(!isActive) { "$id was activated twice without being deactivated" }
            isActive = true; counter.active++; counter.activations++
            this.ctx = ctx
            ctx.pushFrame(IntArray(ctx.size * ctx.size).also { it[id.hashCode().mod(ctx.size * ctx.size)] = 1000 })
        }
        override fun onDeactivate() {
            check(isActive) { "$id was deactivated while not active" }
            isActive = false; counter.active--; ctx = null
        }
        override fun onEvent(event: String) { check(isActive) { "$id got an event while not active" } }
    }

    @Test fun exactlyOneScreenOwnsTheMatrixWhateverHappens() {
        val rnd = Random(2026)
        repeat(60) { round ->
            val h = TestHarness(13)
            val counter = Counter()
            val catalog = FeedCatalog()
            val builtIn = listOf("a", "b", "c").map { Probe(it, counter) }
            val feedProbes = HashMap<String, Probe>()
            fun probe(id: String) = feedProbes.getOrPut(id) { Probe(id, counter) }
            fun all() = (catalog.entries + listOfNotNull(catalog.playing?.takeIf { p -> catalog.entries.none { it.id == p.id } })).map { probe(it.id) }
            val m = ScreenManager(
                screens = { builtIn + all().filter { s -> catalog.entries.any { it.id == s.id } } },
                prefs = h.prefs, ports = h.ports, scheduler = h.scheduler, size = 13,
                extraScreens = { all().filter { s -> catalog.entries.none { it.id == s.id } } },
            ) { }
            val ids = (1..5).map { "toy:t$it" }
            repeat(300) { step ->
                when (rnd.nextInt(14)) {
                    0 -> m.startSession()
                    1 -> if (rnd.nextInt(4) == 0) m.stopSession()
                    2, 3 -> m.next()
                    4 -> m.home()
                    5 -> m.refreshCurrentScreen()
                    6 -> m.selectScreen((ids + "a" + "b" + "c").random(rnd))
                    7 -> { val id = ids.random(rnd); catalog.playing = FeedEntry(id, id, FeedKind.TOY); m.play(id) }
                    8 -> catalog.update(ids.filter { rnd.nextBoolean() }.map { FeedEntry(it, it, FeedKind.TOY) })
                    9 -> catalog.playing = null
                    10 -> { m.enterMenu(); if (rnd.nextBoolean()) m.menuNext(); if (rnd.nextBoolean()) m.commitMenu() }
                    11 -> { m.beginLivePreview(); m.pushLivePreview(IntArray(169)); m.endLivePreview() }
                    12 -> m.dispatchGlyphEvent(Events.CHANGE)
                    13 -> h.prefs.putBoolean(PrefKeys.screenEnabled((ids + "a" + "b" + "c").random(rnd)), rnd.nextBoolean())
                }
                assertTrue("round $round step $step: ${counter.active} screens active", counter.active <= 1)
                if (m.sessionLive && !m.livePreviewActive) assertEquals("round $round step $step: a running session shows one screen", 1, counter.active)
                if (!m.sessionLive) assertEquals("round $round step $step: nothing is active without a session", 0, counter.active)
                val states = (builtIn + feedProbes.values).count { it.isActive }
                assertEquals("the screens agree with the count", counter.active, states)
            }
            m.stopSession()
            assertEquals(0, counter.active)
        }
    }

    @Test fun aRemovedToyThatWasOnTheMatrixIsStoppedBeforeAnythingElseStarts() {
        val h = TestHarness(13); val counter = Counter()
        val catalog = FeedCatalog().also { it.update(listOf(FeedEntry("toy:t1", "t", FeedKind.TOY))) }
        val a = Probe("a", counter); val t1 = Probe("toy:t1", counter)
        val m = ScreenManager({ listOf(a) + if (catalog.entries.isNotEmpty()) listOf(t1) else emptyList() }, h.prefs, h.ports, h.scheduler, 13) { }
        m.startSession(); m.selectScreen("toy:t1"); assertTrue(t1.isActive)
        catalog.update(emptyList())
        m.refreshCurrentScreen()
        assertFalse(t1.isActive); assertTrue(a.isActive); assertEquals(1, counter.active)
    }
}
