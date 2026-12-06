package space.linuxct.glyphworks.screens

import space.linuxct.glyphworks.core.GlyphScreen
import space.linuxct.glyphworks.core.PhoneStatusKind
import space.linuxct.glyphworks.screens.ambient.AmbientScreen

/**
 * Every screen, in the default cycle order. The Toys tab reads a second roster,
 * SCREEN_DISPLAY_NAMES in ui/ScreenNames.kt, keyed by the same ids: add or remove a toy in
 * both lists, or in neither.
 */
object ScreenRegistry {
    fun create(playbackSystemFont: ((String, Int) -> IntArray)? = null): List<GlyphScreen> = listOf(
        AmbientScreen(),
        ClockScreen(),
        EyesScreen(),
        SpeedScreen(),
        BatteryScreen(),
        NotificationsScreen(),
        WeatherScreen(),
        SolarScreen(),
        MoonScreen(),
        DiceScreen(),
        CoinScreen(),
        DinoScreen(),
        BottleScreen(),
        // Rock Paper Scissors is off for now. To bring it back, restore this line
        // and the matching one in DISPLAY_NAMES.
        // RpsScreen(),
        CounterScreen(),
        BreathingScreen(),
        TimerScreen(),
        CompassScreen(),
        LevelScreen(),
        FluidScreen(),
        AiAppScreen(),
        VisualizerScreen(),
        CustomScreen(),
        PhoneStatusScreen(PhoneStatusKind.CELLULAR),
        PhoneStatusScreen(PhoneStatusKind.WIFI),
        PhoneStatusScreen(PhoneStatusKind.RINGER),
        PhoneStatusScreen(PhoneStatusKind.AIRPLANE),
        PhoneStatusScreen(PhoneStatusKind.FLASHLIGHT),
        PhoneStatusScreen(PhoneStatusKind.HOTSPOT),
        PlaybackScreen(playbackSystemFont),
    )
}
