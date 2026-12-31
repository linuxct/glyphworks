# The toys

What each toy in GlyphWorks does. ✅ means a single press of the Essential Key does something.

| Toy | Press | What you see |
|---|:---:|---|
| Ambient | ✅ | Home base. Enable any of 12 backgrounds: digital or analog clock, connection, battery %, download speed, tilt ball, pixel clock, battery gauge, solar path, moon phase, notifications, weather. Press to advance; optionally change automatically every 15 seconds. Music and charging take priority. Night gating and shake-to-show keep it quiet when you want. |
| Clock | – | A stacked HH/MM pixel clock. Themes add a battery bar, a battery ring, or an analog dial in the panel border. |
| Eyes | – | Two eyes that wander and blink. |
| Download Speed | – | Your live network download speed. |
| Battery | – | The matrix fills to your charge level. On the charger it adds a rising wave and a pulsing bolt, or the wattage instead. |
| Solar Path | – | Where the sun sits on today's arc for your location. Without location access it falls back to a 06:00/18:00 day. |
| Moon Phase | – | Tonight's moon on a textured lunar surface: dim maria, bright highlands, a soft terminator and faint earthshine. |
| Notifications | – | Outstanding dismissible notifications: 0–9, then 9+. Choose a large envelope, lowercase “txt”, count with notification dot, or full-size bell/count marquee. Requires Android notification access; unavailable access is different from zero. |
| Now Playing | Optional | Scrolls the current track title and artist across the matrix. Press once to play or pause if enabled. |
| Weather | – | Current conditions and temperature (°C or °F) from Open-Meteo, with optional local atmospheric pressure (hPa). Requires opt-in and approximate location. |
| Dice | ✅ | D4, D6, D8, D12 or D20. Press or shake to roll. |
| Coin Flip | ✅ | Press or shake to flip. Two looks: H/T letters, or a monarch's profile and a euro-style "1". |
| Dino Run | ✅ | An endless runner. Press to start, press to jump. Clip a cactus and your score blinks; one more press starts again. |
| Spin the Bottle | ✅ | Press and the bottle spins about the centre for ~3 s, four or five turns, then ratchets to a stop and bursts. |
| Counter | ✅ | Press for +1, wrapping at 999. Shake to reset. |
| Breathing | ✅ | Press to start or stop a guided breathing pulse. **Time per breath** sets the length of one full cycle, including the pauses. |
| Timer | ✅ | Press to start. The matrix is an hourglass with no hourglass in it: grains fall and the sand rises until every LED is lit, then it chimes. Survives toy switches and process death. |
| Compass | – | A sensor-fused needle with a cardinal ring. |
| Level | – | A bubble that centres in a target ring when the phone is flat and rolls toward the low edge when it isn't. The ring lights up within a few degrees of level. |
| Fluid Simulation | – | Tilt the phone to pour loose grains of sand, a pool of water, or slower, thicker goo around the matrix. Water and goo stay together as they move. Pick a material in Toy settings. |
| Music Visualizer | Optional | An FFT spectrum with three themes and adjustable response. Enable **Play or pause on a single press** to control the current player from the matrix. |
| AI App | – | Shows an animated icon while ChatGPT, Claude, or Gemini is open; otherwise the matrix is blank. Turn on **Detect open AI apps** in Toy settings. |
| Custom Design | ✅ | Plays a design you drew in the Create tab. Its cog picks which one; a press plays, pauses or replays it depending on the design's key mode. |
| Cellular | – | Scrolls the mobile network generation or `OFF` into five signal bars. Without Phone permission the toy and its preview show `?`. Grant access during setup or in **Cellular → Toy settings**. |
| Wi-Fi | – | Wi-Fi arcs indicate signal strength; a slash means disconnected. |
| Ringer | – | Shows sound, vibrate, or silent. |
| Airplane mode | – | The plane flies up and holds when enabled, then flies off the top when disabled. |
| Flashlight | – | A flashlight icon with rays when the torch is on. |
| Hotspot | – | A dot when off. Rings spread outward when enabled and retract when disabled. |

Swipe through the card stack in Glyph Toys to preview each toy. The large preview uses sample data unless you’ve approved a custom toy’s data sources. It then reads those sources automatically. The small cards stay offline.

Use **Active** (Lucent) or the check on the centered card (Classic) to include it in your rotation; keep at least one toy enabled. To reorder, press and hold a toy card, choose **Edit order**, then drag the handles beside the previews and tap **Save order**. The first card is your home toy. **Play on Glyph** and **Toy settings** sit above the cards. Browsing previews does not change the active toy.

To give a local toy or design its own card in that stack, open **Your toys and designs** and use
the entry’s **⋮** menu to add it to Glyph Toys. A new or re-added entry is the last playable card
and the last toy in the Essential Key rotation. Use **Edit order** to move it. Removing its card,
either from Glyph Toys or from the library entry’s **⋮** menu, keeps the original in your library.

Switching a toy off removes it from the rotation immediately. Its card stays in place until you reopen the app. To bring it back, swipe past **Request a toy** to **Disabled toys**, open **Toy settings**, then tap **Enable** beside its preview. The card returns to its saved place without changing which toy plays on the Glyph. **Disabled toys** disappears when all toys are enabled.
The app explains this once: when you first disable a toy, or when you open the Toys tab after updating if you already had toys disabled.

## Ambient backgrounds

Background toggles are independent of the main Glyph Toys list. They cycle in the order shown in
Ambient settings. Upgrading retains your previous background as the only selected background;
automatic changing starts off. One selected background stays fixed, and none leaves a blank
background while music and charging can still appear.

A press advances the selected background even under an overlay, unless the music visualizer is
showing and you have enabled **Play or pause on a single press**. Turn off **Show music
visualizer** in Ambient settings if you prefer to keep seeing your background during music. Automatic
cycling pauses while an overlay, night setting, or shake setting hides the background. It gives the
background a fresh 15 seconds when it returns, and a manual press also restarts that interval.
Music has priority over charging. Phone (3)'s Glyph Button uses the same background action.

Enable **AI app open on Glyph** in Ambient settings to show a Glyph icon while ChatGPT, Claude,
or Gemini is in the foreground. Recognized full-screen Gemini windows hosted by the Google app
also count; Google Search, floating Assistant windows, and browser chatbots don't. Detection
depends on the window events Android provides. This is off by default, requires the GlyphWorks
accessibility service, and doesn't read screen contents or tell whether a model is responding.
Gemini and Claude pulse in place. ChatGPT keeps its shape while a highlight sweeps around it.
Music and charging take priority; the normal background resumes when you leave the AI app.
The standalone **AI App** toy uses the same detection and icons, with a separate opt-in.

**Phone status indicators** in Ambient settings can show ringer, airplane mode, flashlight, and
hotspot changes. Airplane mode, flashlight, and hotspot can also stay on the matrix while enabled.
They are off by default. Music and charging take priority, then status changes, then persistent
icons (flashlight, hotspot, airplane mode), then AI App and the normal background. Cellular and
Wi-Fi are only available as standalone toys. A `?` means the system hasn't made the status available.

Configure appearance in each individual toy's settings: Ambient shares the Notifications style,
Weather units, clock preferences, and visualizer settings. Its charging indicator and Battery gauge
background use the Battery toy's gauge/wattage setting. Ambient's former separate charging-style
preference is discarded on upgrade; the Battery toy's preference is preserved. The charging
indicator can still be switched on or off in Ambient.

## Notifications

Android exposes outstanding notifications rather than a dependable unread-message count across
apps. GlyphWorks counts dismissible notification entries, excluding ongoing services and media
controls. Group summaries are counted only when no child notifications represent that group.
One notification containing several messages still counts as one; opening the notification shade
alone does not clear it.

Grant **notification access** from the toy's settings. This is separate from the Timer's permission
to post notifications. The Notifications toy keeps only counting metadata in memory, never reads notification titles or
message text, and never dismisses notifications or marks them read. The same source and display
renderer serve the standalone toy and Ambient.

The Notifications settings offer four display styles. Envelope and “txt” place a compact count
under a label; the notification-dot style gives the count most of the panel. The bell marquee
holds a full-size bell for 3 seconds, slides left into the full-size count over 1 second, holds it
for 3 seconds, then slides left into the returning bell. It restarts at the bell when revealed or
when switching styles. Counts continue updating during the animation. The default remains “txt”.

## Now Playing

Select **Now Playing → Toy settings → Notification access** to allow GlyphWorks to read Android
media sessions. Start a track in a media player and choose **Play on Glyph** to show its title
and artist. The card preview uses a sample track, never your real listening activity.

Turn on **Play or pause on a single press** in either Now Playing or Music Visualizer.
One Essential Key press pauses the track, another resumes it. Tapping the preview only
pauses or resumes the sample track.

The toy prefers a playing session to paused or stopped sessions. If the player omits a field,
only the available detail appears; if both are missing it shows “Playing”. Pausing or stopping
replaces the track with its state. “Nothing playing” means there is no active session;
“Unavailable” means access or a usable playback state is missing.

## Weather

Enable Weather in its settings and grant approximate location. To follow location changes while
locked or on AOD, also choose **Allow all the time** in Android's location settings. With only
foreground access, location updates while the app is visible; weather can continue refreshing for
that last location while locked.

Weather normally refreshes about every 15 minutes while in use, and after a meaningful location
change. It keeps a local observation for offline use for up to two hours, then shows an unavailable
state. Android may defer background updates in deep idle. Turning Weather off or revoking
approximate-location access clears its cache; disabling device location preserves the last weather
as stale until it expires.

The weather icon and temperature each hold for 3 seconds, separated by a roughly 1-second slide
from right to left. Enable **Show atmospheric pressure** in Weather settings to add a third panel
after temperature, including in Ambient. It shows local surface pressure at the approximate location’s
elevation (not pressure adjusted to sea level), rounded to the nearest hectopascal (hPa). If the
observation has no pressure reading, Weather skips that panel. Returning to Weather restarts
at the icon. Conditions include clear day/night,
partly cloudy, overcast, fog, rain, snow and thunderstorms. Artwork is drawn separately for the
Phone (4a) Pro's 13×13 panel and Phone (3)'s 25×25 panel.

Weather data by [Open-Meteo](https://open-meteo.com/), licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). See the
[privacy policy](privacy.md) for what a weather request sends.

## Brightness

The Glyph brightness setting **scales** each frame instead of normalising it. A 50 % grey stays half
as bright as white at every level, rather than being stretched back up to full white. So grey is a
shade you can actually draw with.
