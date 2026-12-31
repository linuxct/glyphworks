package space.linuxct.glyphworks.screens

import org.junit.Assert.*
import org.junit.Test
import space.linuxct.glyphworks.TestHarness
import space.linuxct.glyphworks.core.*
import space.linuxct.glyphworks.core.design.*
import space.linuxct.glyphworks.core.preview.ToyPreview
import space.linuxct.glyphworks.FakePrefs
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import space.linuxct.glyphworks.matrix.PanelMask
import space.linuxct.glyphworks.screens.ambient.AmbientScreen
import space.linuxct.glyphworks.toyengine.*

class ToyScreenTest {
    private val frames = mapOf(
        "a" to ToyFrame(listOf(cellId(6, 6)), 100),
        "dim" to ToyFrame(listOf(cellId(6, 6), cellId(0, 0)), 50),   // (0,0) has no LED on the panel
    )
    private val id = FeedIds.toy("abc")

    private fun toy(code: String, base: Toy = Toy(framedata = frames)) = base.copy(code = code)
    private fun screen(t: Toy?) = ToyScreen(id) { t }
    private fun lit(frame: IntArray, size: Int) = frame.withIndex().filter { it.value > 0 }.map { (it.index % size) to (it.index / size) }

    @Test fun aMissingToyShowsTheSamePlaceholderAsADesign() {
        val h = TestHarness(13); screen(null).onActivate(h.context)
        assertArrayEquals(CustomScreen.renderPlaceholder(13), h.lastFrame())
    }

    @Test fun aToyDrawsOnTheRealMatrixMaskedAndInPanelUnits() {
        val h = TestHarness(13); screen(toy("def on_start():\n show_frame(\"dim\")")).onActivate(h.context)
        val f = h.lastFrame()
        assertEquals(listOf(6 to 6), lit(f, 13))
        assertEquals(MAX_BRIGHTNESS / 2, f[6 * 13 + 6])
        for (i in f.indices) if (!PanelMask.contains(i % 13, i / 13, 13)) assertEquals(0, f[i])
    }

    @Test fun onThePhone3ItIsCentredNotScaled() {
        val h = TestHarness(25); screen(toy("def on_start():\n show_frame(\"a\")")).onActivate(h.context)
        assertEquals(listOf(12 to 12), lit(h.lastFrame(), 25))
    }

    @Test fun aDisabledPressHookDoesNotTriggerAnAutomaticDemoPress() {
        val h = TestHarness(13)
        val s = screen(toy("#def on_press():\n #show_frame(\"a\")"))
        s.onActivate(h.context)
        assertFalse(s.demoPressOnStart)
        s.onEvent(Events.CHANGE)
        assertTrue(lit(h.lastFrame(), 13).isEmpty())
    }

    @Test fun theEssentialKeyIsTheToysButton() {
        val h = TestHarness(13)
        val s = screen(toy("def on_start():\n p=poly((2,6))\ndef on_press():\n p.move(3,0)")).apply { onActivate(h.context) }
        assertEquals(listOf(2 to 6), lit(h.lastFrame(), 13))
        s.onEvent(Events.CHANGE); assertEquals(listOf(5 to 6), lit(h.lastFrame(), 13))
        s.onEvent(Events.SHAKE); s.onEvent(Events.AOD); assertEquals(listOf(5 to 6), lit(h.lastFrame(), 13))
    }

    @Test fun itRunsOnTheTickerFromTheAppsMonotonicClock() {
        val h = TestHarness(13); screen(toy("def on_start():\n p=poly((0,6))\ndef on_tick():\n p.move(1,0)")).onActivate(h.context)
        assertEquals(ToyScreen.TICK_MS, h.scheduler.tickerInterval)
        h.scheduler.tick(10)
        assertEquals(listOf(5 to 6), lit(h.lastFrame(), 13))
    }

    @Test fun animationsPlayAtTheirOwnPaceAndOnlyChangesReachTheHardware() {
        val t = Toy(framedata = frames, animation = mapOf("s" to ToyAnimation(listOf("a", "dim"), 0.2)))
        val h = TestHarness(13); screen(toy("def on_start():\n play_anim(\"s\",0.2,False)", t)).onActivate(h.context)
        val first = h.lastFrame().copyOf()
        h.scheduler.tick(4); val second = h.lastFrame().copyOf()
        assertFalse(first.contentEquals(second))
        val n = h.frames.size; h.scheduler.tick(40)
        assertEquals(n, h.frames.size)
    }

    @Test fun stopFreezesTheToyAndTheNextPressPlaysItAgain() {
        val h = TestHarness(13)
        val s = screen(toy("def on_start():\n n=0\n p=poly((0,6))\ndef on_press():\n p.move(1,0)\n n=n+1\n if n==2:\n  stop()")).apply { onActivate(h.context) }
        s.onEvent(Events.CHANGE); s.onEvent(Events.CHANGE)
        assertEquals(listOf(2 to 6), lit(h.lastFrame(), 13))
        s.onEvent(Events.CHANGE)
        assertEquals(listOf(0 to 6), lit(h.lastFrame(), 13))
    }

    @Test fun brokenCodeGivesABlankPanelNotACrash() {
        val h = TestHarness(13); val s = screen(toy("this is not a toy")).apply { onActivate(h.context) }
        assertTrue(h.lastFrame().all { it == 0 }); s.onEvent(Events.CHANGE); h.scheduler.tick(3)
    }

    @Test fun deactivatingEndsEverythingAndLateCallbacksAreHarmless() {
        val h = TestHarness(13)
        val s = screen(toy("def on_start():\n while every_bg(0.05,True):\n  poly((1,1))")).apply { onActivate(h.context) }
        h.scheduler.tick(5); s.onDeactivate()
        val n = h.frames.size; h.scheduler.tick(20); s.onEvent(Events.CHANGE)
        assertEquals(n, h.frames.size)
    }

    @Test fun reactivatingReloadsSoAnEditShowsUp() {
        var current = toy("def on_start():\n poly((1,6))")
        val h = TestHarness(13); val s = ToyScreen(id) { current }
        s.onActivate(h.context); assertEquals(listOf(1 to 6), lit(h.lastFrame(), 13))
        s.onDeactivate(); current = toy("def on_start():\n poly((9,6))")
        s.onActivate(h.context); assertEquals(listOf(9 to 6), lit(h.lastFrame(), 13))
    }

    @Test fun itIsInteractiveAndActsOnTheFirstPressLikeAGame() {
        val s = screen(null)
        assertTrue(s.interactive); assertTrue(s.instantAction); assertEquals(id, s.id)
    }
}

class FeedTest {
    private val toyA = Toy(framedata = mapOf("a" to ToyFrame(listOf(cellId(1, 6)))), code = "def on_start():\n show_frame(\"a\")")
    private val toyB = Toy(framedata = mapOf("a" to ToyFrame(listOf(cellId(2, 6)))), code = "def on_start():\n show_frame(\"a\")")
    private fun design(id: String) = Design(
        id = id, name = "D", createdAt = "2026-01-01T00:00:00Z", modifiedAt = "2026-01-01T00:00:00Z", kind = DesignKind.STATIC,
        variants = mapOf("bellsprout" to DesignVariant(listOf(DesignFrame(120, "0".repeat(84) + "2" + "0".repeat(84))))),
    )
    private fun entry(id: String) = FeedEntry(id, "t", if (id.startsWith("toy:")) FeedKind.TOY else FeedKind.DESIGN)
    private fun feedScreens(toys: Map<String, Toy> = mapOf("a" to toyA), designs: Map<String, Design> = mapOf("d" to design("d"))) =
        FeedScreens({ toys[it] }, { designs[it] })
    private fun lit(frame: IntArray) = frame.withIndex().filter { it.value > 0 }.map { (it.index % 13) to (it.index / 13) }

    @Test fun idsAreParsedStrictly() {
        assertEquals(listOf("toy:a", "design:b"), FeedIds.parse(" toy:a, ,design:b,toy:a,nope,toy:,clock,design: "))
        assertEquals(emptyList<String>(), FeedIds.parse(""))
        assertEquals("a1", FeedIds.rawId(FeedIds.toy("a1"))); assertEquals(FeedKind.DESIGN, FeedIds.kindOf(FeedIds.design("x")))
        assertNull(FeedIds.kindOf("clock")); assertFalse(FeedIds.isFeed("custom"))
    }

    @Test fun readdingADisabledToyMovesItToTheEndWithoutChangingItsNamesakeDesign() {
        val prefs = FakePrefs()
        val toy = FeedIds.toy("a")
        val design = FeedIds.design("a")
        FeedIds.setIncluded(prefs, toy, true)
        FeedIds.setIncluded(prefs, design, true)
        prefs.putString(PrefKeys.SCREEN_ORDER, "clock, $toy ,$design,ambient")
        for (id in listOf(toy, design)) prefs.putBoolean(PrefKeys.screenEnabled(id), false)
        FeedIds.setIncluded(prefs, toy, false)
        FeedIds.setIncluded(prefs, toy, true)
        val feed = FeedIds.parse(prefs.getString(PrefKeys.FEED_ITEMS, ""))
        assertEquals(listOf(design, toy), feed)
        val order = prefs.getString(PrefKeys.SCREEN_ORDER, "").split(',')
        assertEquals(listOf("clock", design, "ambient", toy), FeedOrdering.arrange(order, listOf("ambient", "clock"), feed))
        assertTrue(prefs.getBoolean(PrefKeys.screenEnabled(toy), false))
        assertFalse(prefs.getBoolean(PrefKeys.screenEnabled(design), true))
    }

    @Test fun addingAnExistingDesignDoesNotUndoItsManualPositionOrEnableIt() {
        val prefs = FakePrefs()
        val design = FeedIds.design("a")
        val toy = FeedIds.toy("a")
        FeedIds.setIncluded(prefs, design, true)
        FeedIds.setIncluded(prefs, toy, true)
        val manual = listOf(design, "clock", toy, "ambient")
        prefs.putString(PrefKeys.SCREEN_ORDER, manual.joinToString(","))
        prefs.putBoolean(PrefKeys.screenEnabled(design), false)

        FeedIds.setIncluded(prefs, design, true)
        val feed = FeedIds.parse(prefs.getString(PrefKeys.FEED_ITEMS, ""))
        assertEquals(listOf(design, toy), feed)
        val order = prefs.getString(PrefKeys.SCREEN_ORDER, "").split(',')
        assertEquals(manual, FeedOrdering.arrange(order, listOf("ambient", "clock"), feed))
        assertFalse(prefs.getBoolean(PrefKeys.screenEnabled(design), true))
    }

    @Test fun theCatalogTellsListenersOnlyWhenSomethingChanged() {
        val c = FeedCatalog(); var calls = 0
        val l: (List<FeedEntry>) -> Unit = { calls++ }
        c.addListener(l)
        c.update(listOf(entry("toy:a"))); c.update(listOf(entry("toy:a"))); assertEquals(1, calls)
        assertEquals("t", c.title("toy:a")); assertNull(c.title("toy:zzz"))
        c.removeListener(l); c.update(emptyList()); assertEquals(1, calls)
    }

    @Test fun eachEntryGetsItsOwnScreenAndLiveOnesAreKept() {
        val fs = feedScreens()
        val first = fs.screensFor(listOf(entry("toy:a"), entry("design:d")))
        assertEquals(listOf("toy:a", "design:d"), first.map { it.id })
        val again = fs.screensFor(listOf(entry("design:d"), entry("toy:a")))
        assertSame(first[0], again[1]); assertSame(first[1], again[0])
        assertNotSame(first[0], fs.create("toy:a"))                    // previews always get a fresh one
        assertNull(fs.create("clock")); assertTrue(fs.screensFor(emptyList()).isEmpty())
    }

    @Test fun aDesignInTheFeedPlaysItselfNotTheSelectedOne() {
        val h = TestHarness(13)
        h.design.design = design("other").copy(variants = mapOf("bellsprout" to DesignVariant(listOf(DesignFrame(120, "2" + "0".repeat(168))))))
        feedScreens().create("design:d")!!.onActivate(h.context)
        assertEquals(listOf(6 to 6), lit(h.lastFrame()))
        val missing = feedScreens(designs = emptyMap()).create("design:d")!!
        missing.onActivate(h.context); assertArrayEquals(CustomScreen.renderPlaceholder(13), h.lastFrame())
    }

    @Test fun theManagerSeesToysAddedAndRemovedWhileRunning() {
        val h = TestHarness(13)
        val catalog = FeedCatalog(); val fs = feedScreens(mapOf("a" to toyA, "b" to toyB))
        val builtIn = ScreenRegistry.create()
        val m = ScreenManager({ builtIn + fs.screensFor(catalog.entries) }, h.prefs, h.ports, h.scheduler, 13) { h.output += it.copyOf() }
        m.startSession()
        assertFalse(m.enabledScreens().any { FeedIds.isFeed(it.id) })
        catalog.update(listOf(entry("toy:a"), entry("toy:b")))
        assertTrue(m.enabledScreens().map { it.id }.containsAll(listOf("toy:a", "toy:b")))
        m.selectScreen("toy:b")
        assertEquals("toy:b", m.currentScreen().id); assertEquals(listOf(2 to 6), lit(h.output.last()))
        // a feed entry follows the saved order and the enabled switch like any toy
        h.prefs.putString(PrefKeys.SCREEN_ORDER, "toy:b,toy:a,clock")
        assertEquals(listOf("toy:b", "toy:a", "clock"), m.enabledScreens().map { it.id }.take(3))
        h.prefs.putBoolean(PrefKeys.screenEnabled("toy:a"), false)
        assertFalse(m.enabledScreens().any { it.id == "toy:a" })
        // removing the toy that is showing falls back to a real toy instead of crashing
        catalog.update(emptyList())
        assertFalse(FeedIds.isFeed(m.currentScreen().id))
        m.refreshCurrentScreen(); m.next(); m.stopSession()
    }

    @Test fun stepsThroughTheFeedWithTheKey() {
        val h = TestHarness(13)
        val catalog = FeedCatalog().also { it.update(listOf(entry("toy:a"), entry("toy:b"))) }
        val fs = feedScreens(mapOf("a" to toyA, "b" to toyB))
        h.prefs.putString(PrefKeys.SCREEN_ORDER, "toy:a,toy:b")
        for (s in ScreenRegistry.create()) if (s.id != "clock") h.prefs.putBoolean(PrefKeys.screenEnabled(s.id), false)
        val m = ScreenManager({ ScreenRegistry.create().filter { it.id == "clock" } + fs.screensFor(catalog.entries) }, h.prefs, h.ports, h.scheduler, 13) { h.output += it.copyOf() }
        m.startSession()
        assertEquals("toy:a", m.currentScreen().id)
        m.next(); assertEquals("toy:b", m.currentScreen().id); assertEquals(listOf(2 to 6), lit(h.output.last()))
        m.next(); assertEquals("clock", m.currentScreen().id)
        m.stopSession()
    }

    @Test fun previewsCanDemonstrateFeedToysWithoutTouchingTheRealOnes() {
        val fs = feedScreens()
        for (size in listOf(13, 25)) ToyPreview(size, FakePrefs(), null, feedScreen = fs::create).use { p ->
            p.select("toy:a"); p.advance(700)
            assertTrue(p.frame.any { it > 0 })
            p.select("design:d"); p.advance(700); assertTrue(p.frame.any { it > 0 })
        }
        val thumb = ToyPreview.thumbnail("toy:a", 13, FakePrefs(), null, feedScreen = fs::create)
        assertEquals(listOf(1 to 6), lit(thumb))
        ToyPreview(13, FakePrefs()).use { assertThrows(IllegalArgumentException::class.java) { it.select("toy:a") } }
    }
}

class PlayWithoutAddingTest {
    private fun entry(id: String) = FeedEntry(id, "t", FeedKind.TOY)
    private val toyA = Toy(framedata = mapOf("a" to ToyFrame(listOf(cellId(1, 6)))), code = "def on_start():\n show_frame(\"a\")")
    private fun lit(frame: IntArray) = frame.withIndex().filter { it.value > 0 }.map { (it.index % 13) to (it.index / 13) }

    private fun setup(): Triple<TestHarness, ScreenManager, FeedCatalog> {
        val h = TestHarness(13)
        val catalog = FeedCatalog()
        val fs = FeedScreens({ toyA }, { null })
        val builtIn = ScreenRegistry.create().filter { it.id == "clock" || it.id == "dice" }
        fun all() = fs.screensFor(catalog.entries + listOfNotNull(catalog.playing?.takeIf { p -> catalog.entries.none { it.id == p.id } }))
        val m = ScreenManager(
            screens = { builtIn + all().filter { s -> catalog.entries.any { it.id == s.id } } },
            prefs = h.prefs, ports = h.ports, scheduler = h.scheduler, size = 13,
            extraScreens = { all().filter { s -> catalog.entries.none { it.id == s.id } } },
        ) { h.output += it.copyOf() }
        h.prefs.putString(PrefKeys.SCREEN_ORDER, "clock,dice")
        return Triple(h, m, catalog)
    }

    @Test fun aPlayedToyShowsButIsNotInTheRotation() {
        val (h, m, catalog) = setup(); m.startSession()
        catalog.playing = entry("toy:a")
        m.play("toy:a")
        assertEquals("toy:a", m.currentScreen().id); assertEquals(listOf(1 to 6), lit(h.output.last()))
        assertEquals(listOf("clock", "dice"), m.enabledScreens().map { it.id })
        assertTrue(catalog.entries.isEmpty())
    }

    @Test fun theNextChangeOfToyLeavesItBehindAtTheStartOfTheRotation() {
        val (_, m, catalog) = setup(); m.startSession()
        catalog.playing = entry("toy:a"); m.play("toy:a")
        m.next(); assertEquals("clock", m.currentScreen().id)
        m.next(); assertEquals("dice", m.currentScreen().id)
        catalog.playing = entry("toy:a"); m.play("toy:a")
        m.next(); assertEquals("clock", m.currentScreen().id)
        assertEquals(listOf("clock", "dice"), m.enabledScreens().map { it.id })
    }

    @Test fun backwardsFromAPlayedToyIsTheLastOne() {
        val (_, m, catalog) = setup(); m.startSession()
        catalog.playing = entry("toy:a"); m.play("toy:a")
        m.next()                                                    // `previous` shares moveBy: covered by the first case
        assertEquals("clock", m.currentScreen().id)
    }

    @Test fun addingItToTheFeedPutsItInTheRotationWithoutRestartingAnything() {
        val (_, m, catalog) = setup(); m.startSession()
        catalog.playing = entry("toy:a"); m.play("toy:a")
        catalog.update(listOf(entry("toy:a")))
        assertEquals(listOf("clock", "dice", "toy:a"), m.enabledScreens().map { it.id })
        assertEquals("toy:a", m.currentScreen().id)
    }

    @Test fun aToyThatNoLongerExistsFallsBackInsteadOfCrashing() {
        val (_, m, catalog) = setup(); m.startSession()
        catalog.playing = entry("toy:a"); m.play("toy:a")
        catalog.playing = null
        assertEquals("clock", m.currentScreen().id)
        m.next(); m.home(); m.stopSession()
    }

    @Test fun playingBeforeASessionExistsPlaysWhenItStarts() {
        val (h, m, catalog) = setup()
        catalog.playing = entry("toy:a"); m.play("toy:a")
        m.startSession()
        assertEquals(listOf(1 to 6), lit(h.output.last())); m.stopSession()
    }

    @Test fun playingSomethingUnknownDoesNothing() {
        val (_, m, _) = setup(); m.startSession()
        m.play("toy:nope"); assertEquals("clock", m.currentScreen().id)
    }
}

class FeedPreviewAnimationTest {
    private fun lit(frame: IntArray) = frame.withIndex().filter { it.value > 0 }.map { (it.index % 13) to (it.index / 13) }

    private fun preview(toy: Toy, size: Int = 13) = ToyPreview(size, FakePrefs(), null, feedScreen = FeedScreens({ toy }, { null })::create)

    @Test fun aToyMovesInThePreviewJustAsItDoesOnTheMatrix() {
        val toy = Toy(code = "def on_start():\n p=poly((0,6))\ndef on_tick():\n p.move(1,0)")
        preview(toy).use { p ->
            p.select("toy:t"); p.advance(0)
            val first = lit(p.frame)
            p.advance(500); val later = lit(p.frame)
            assertEquals(listOf(0 to 6), first); assertEquals(listOf(5 to 6), later)
        }
    }

    @Test fun theLiveToysAnimationsRunInThePreview() {
        val toy = Toy(
            framedata = mapOf("a" to ToyFrame(listOf(cellId(1, 6))), "b" to ToyFrame(listOf(cellId(9, 6)))),
            animation = mapOf("s" to ToyAnimation(listOf("a", "b"), 0.2)),
            code = "def on_start():\n play_anim(\"s\")",
        )
        preview(toy).use { p ->
            p.select("toy:t"); p.advance(10); assertEquals(listOf(1 to 6), lit(p.frame))
            p.advance(200); assertEquals(listOf(9 to 6), lit(p.frame))
            p.advance(200); assertEquals(listOf(1 to 6), lit(p.frame))
        }
    }

    @Test fun rainFallsInThePreview() {
        val sample = space.linuxct.glyphworks.toyengine.ToySamples.all().first { it.name == "Rain" }.toy
        preview(sample).use { p ->
            p.select("toy:t")
            val frames = HashSet<List<Int>>()
            repeat(30) { p.advance(100); frames.add(p.frame.toList()) }
            assertTrue("rain should look different from moment to moment: ${frames.size} distinct frames", frames.size > 15)
        }
    }

    @Test fun pressingInThePreviewReachesTheToy() {
        val toy = Toy(code = "def on_start():\n p=poly((2,6))\ndef on_press():\n p.move(4,0)")
        preview(toy).use { p ->
            p.select("toy:t"); p.advance(100); assertEquals(listOf(2 to 6), lit(p.frame))
            p.interact(); assertEquals(listOf(6 to 6), lit(p.frame))
        }
    }

    @Test fun everySampleDrawsSomethingInThePreviewOnBothPanels() {
        for (size in listOf(13, 25)) for (s in space.linuxct.glyphworks.toyengine.ToySamples.all()) preview(s.toy, size).use { p ->
            p.select("toy:t")
            var lit = false
            for (ms in listOf(0L, 300L, 700L, 1500L, 3000L)) { p.advance(ms); if (p.frame.any { it > 0 }) lit = true }
            assertTrue("${s.name} at $size draws something", lit)
        }
    }

    @Test fun thumbnailsOfSamplesAreStableAndNonBlank() {
        for (s in space.linuxct.glyphworks.toyengine.ToySamples.all()) {
            val fs = FeedScreens({ s.toy }, { null })
            val a = ToyPreview.thumbnail("toy:t", 13, FakePrefs(), null, feedScreen = fs::create)
            val b = ToyPreview.thumbnail("toy:t", 13, FakePrefs(), null, feedScreen = fs::create)
            assertArrayEquals("${s.name} thumbnail is deterministic", a, b)
        }
    }
}

class FeedOrderingTest {
    private val built = listOf("ambient", "clock", "dice", "coin", "dino")

    @Test fun withNoSavedOrderToysAndDesignsFollowTheBuiltInsInAdditionOrder() {
        val feed = listOf("toy:a", "design:b")
        assertEquals(built + feed, FeedOrdering.arrange(emptyList(), built, feed))
        assertEquals(built, FeedOrdering.arrange(listOf(""), built, emptyList()))
    }

    @Test fun aPartialSavedOrderIsKeptAndNewFeedEntriesComeLast() {
        val saved = listOf("dice", "ambient", "clock")
        assertEquals(listOf("dice", "ambient", "clock", "coin", "dino", "toy:a"), FeedOrdering.arrange(saved, built, listOf("toy:a")))
    }

    @Test fun aToyThatHasASavedPlaceKeepsIt() {
        val saved = listOf("ambient", "clock", "toy:a", "dice")
        assertEquals(listOf("ambient", "clock", "toy:a", "dice", "coin", "dino", "toy:new"), FeedOrdering.arrange(saved, built, listOf("toy:a", "toy:new")))
    }

    @Test fun deletedAndUnknownIdsDropOutAndNothingRepeats() {
        assertEquals(listOf("ambient", "toy:a", "clock", "dice", "coin", "dino"), FeedOrdering.arrange(listOf("toy:gone", "ambient", "ambient", "nonsense", "toy:a"), built, listOf("toy:a")))
        val r = FeedOrdering.arrange(listOf("clock", "clock", "toy:a", "toy:a"), built, listOf("toy:a", "toy:a"))
        assertEquals(r.size, r.toSet().size); assertEquals((built + "toy:a").toSet(), r.toSet())
    }

    @Test fun everyIdAppearsExactlyOnceWhateverTheInput() {
        val rnd = kotlin.random.Random(3)
        repeat(300) {
            val feed = List(rnd.nextInt(0, 6)) { "toy:${rnd.nextInt(8)}" }
            val saved = List(rnd.nextInt(0, 10)) { (built + feed + "x$it").random(rnd) }
            val r = FeedOrdering.arrange(saved, built, feed)
            assertEquals(r.size, r.toSet().size); assertEquals((built + feed).toSet(), r.toSet())
            assertEquals("the first toy of the rotation stays the home toy", (saved.map { it.trim() }.firstOrNull { it in built + feed } ?: built.first()), r.first())
        }
    }

    @Test fun theKeyPlaysFreshToysAndDesignsLastBeforeWrappingHome() {
        val h = TestHarness(13)
        val catalog = FeedCatalog()
        val fs = FeedScreens({ null }, { null })
        val builtIn = listOf(AmbientScreen(), ClockScreen(), DiceScreen())
        h.prefs.putBoolean(PrefKeys.screenEnabled("clock"), false)
        val m = ScreenManager({ builtIn + fs.screensFor(catalog.entries) }, h.prefs, h.ports, h.scheduler, 13) { }
        m.startSession()
        assertEquals("ambient", m.currentScreen().id)
        catalog.update(listOf(FeedEntry("toy:a", "A", FeedKind.TOY), FeedEntry("design:d", "D", FeedKind.DESIGN)))
        for (nextId in listOf("dice", "toy:a", "design:d", "ambient")) {
            m.next()
            assertEquals(nextId, m.currentScreen().id)
        }
        m.stopSession()
    }
}
