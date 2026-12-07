<p align="center" width="100%">
  <img src="art/ic_launcher_512.png" alt="GlyphWorks logo" width="160"><br/>
</p>

# GlyphWorks

**Glyph Toys on the Nothing Phone (4a) Pro, driven by the Essential Key.**

[![Latest Version](https://img.shields.io/github/v/release/linuxct/glyphworks)](https://github.com/linuxct/glyphworks/releases/latest)
![Compatibility](https://img.shields.io/badge/compatible-Nothing%20Phone%204(a)%20Pro-black)
![Compatibility](https://img.shields.io/badge/compatible-Nothing%20Phone%203-white)
[![License: AGPL v3](https://img.shields.io/badge/license-AGPL--3.0-black.svg)](LICENSE)

> **Vibe-coded project notice:** This app was designed by humans but its code was written from scratch by Claude & Codex.

---

## Download

<p align="center">
  <a href="https://github.com/linuxct/glyphworks/releases/latest">
    <img src="https://i.imgur.com/eKVKAIk.png" alt="Download from GitHub"><br/>
  </a>
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=space.linuxct.glyphworks">
    <img src="https://i.imgur.com/RvsPBjV.png" alt="Download from Google Play"><br/>
  </a>
</p>

## Screenshots

| Glyph Toys | Toy settings | Your toys and designs |
|:---:|:---:|:---:|
| <a href="https://i.imgur.com/TxTS87k.png"><img src="https://i.imgur.com/TxTS87k.png" alt="The toy list" width="230"></a> | <a href="https://i.imgur.com/uKybpck.png"><img src="https://i.imgur.com/uKybpck.png" alt="Settings for one toy" width="230"></a> | <a href="https://i.imgur.com/feRYL5c.png"><img src="https://i.imgur.com/feRYL5c.png" alt="The list of your designs" width="230"></a> |
| **Pixel editor** | **Settings** | **Tutorials** |
| <a href="https://i.imgur.com/KCaXzDX.png"><img src="https://i.imgur.com/KCaXzDX.png" alt="The pixel editor" width="230"></a> | <a href="https://i.imgur.com/4qhhCzE.png"><img src="https://i.imgur.com/4qhhCzE.png" alt="The settings tab" width="230"></a> | <a href="https://i.imgur.com/vEEdbIY.png"><img src="https://i.imgur.com/vEEdbIY.png" alt="The Essential Key tutorial" width="230"></a> |

## What is this?

The Phone (4a) Pro has a Glyph Matrix but no Glyph Button, so Nothing gives it a single always-on
toy that you can't tap or switch.

GlyphWorks remaps the **Essential Key** to do that job. You get 29 toys, a pixel editor for your own
designs, and control of all of them from the key — on the lock screen, on the always-on display, and
while you use the phone. The Phone (3) works too, through its real Glyph Button.

## How the key works

An accessibility service counts your presses and acts on them. It also dismisses Essential Space and
Essential Voice if the system opens them.

**Regular mode** (default)

- **1 press** — the current toy's action (change Ambient background, roll, flip, +1, start the timer…)
- **2 presses** — next toy
- **3 presses** — back to the first toy in your list

**Menu mode** (optional)

Same, except 2 presses open a picker on the matrix. One press then cycles through your toys, which
is quicker when the toy you want is far away. Double press again to confirm, or wait a few seconds.
It's selected once the matrix stops blinking.

The Tutorials tab in the app shows all of this as an animation, plus how to set up the key in
Nothing OS.

## Toys

**Interactive** (a single press does something): Ambient · Dice · Coin Flip · Dino Run ·
Spin the Bottle · Counter · Breathing · Timer · Custom Design

**Passive:** Clock · Eyes · Download Speed · Battery · Solar Path · Moon Phase · Notifications ·
Weather · Compass · Level · Fluid Simulation · Music Visualizer · Now Playing · AI App
· Cellular · Wi-Fi · Ringer · Airplane mode · Flashlight · Hotspot

Ambient cycles through the backgrounds you enable, with a single press or optionally every
15 seconds. Its 12 choices include the new **Notifications** and **Weather** displays, and music
and charging still take priority. Notifications shows **0–9**, then **9+**, with a choice of envelope,
lowercase “txt”, notification dot, or a full-size bell/count marquee. Ambient uses the individual
toys' settings, including Battery's charging display and the Notifications style.
Weather slides from the condition icon to temperature (°C or °F). Enable **Show atmospheric pressure** in Weather settings to add local surface pressure in hPa when available.

The **AI App** toy shows a supported foreground app’s icon, or leaves the matrix dark. The same
icons are available as an Ambient overlay. Both are opt-in and need the GlyphWorks accessibility
service. They do not read screen contents or detect model activity.
Ambient can also show changes to ringer, airplane mode, flashlight, or hotspot, and keep the last
three visible while enabled. Cellular and Wi-Fi signal are dedicated toys.

Disabled toys leave the card stack the next time you open the app. To bring one back in its saved
order, swipe past **Request a toy**, open **Disabled toys → Toy settings**, and tap **Enable**.
[`docs/TOYS.md`](docs/TOYS.md) covers the controls and what each toy does.

## Custom designs

The **Create** tab is a full pixel editor for the Glyph Matrix — static images or animations, with a
live preview on the real matrix while you draw. The `Custom Design` toy plays whichever one you pick.

Designs export and import as a single JSON file, so you can share them with anyone else running
GlyphWorks. The format is documented in [`docs/glyph-design-format.md`](docs/glyph-design-format.md).
Import also accepts some third-party Glyph design formats: open one and it converts on the way in,
keeping its frames, timings and per-pixel brightness, and lands as an ordinary design.
The Tutorials tab has a guided walkthrough of the editor.

Try [Dark Knight](docs/designs/dark-knight.json), a static bat emblem for both phones. Download
the JSON and choose **Create → Import**. It plays as a Custom Design, not an incoming-call alert.

## Setup

Install, open, and the app's built-in onboarding process walks you through it. In short:

1. Turn on the accessibility service (sideloaded builds may need *Allow restricted settings* first).
2. Pick GlyphWorks as your always-on Glyph Toy.
3. Grant what you want: microphone (visualizer), approximate location (solar path, compass and
   optional weather), permission to post notifications and exact alarms (timer). **Notifications**
   and **Now Playing** share a separate **notification access** setting. Use **Set up Weather** during onboarding,
   or **Settings → Initial setup → Weather & location**, to enable weather and allow location
   **all the time** if you want it to follow your movements while the phone is locked.
4. Hand the key over — keep Essential Space and Recorder enabled, then:
   - Settings → Intelligence Toolkit → **Essential Key Settings** → turn **on** "Activate with single
     tap before use"
   - Settings → Intelligence Toolkit → **Essential Voice** → turn **off** "Activate via Essential Key"
5. Press the key twice.

The **Make Ambient your own** tutorial explains background selection, key presses, automatic cycling,
and notification/weather setup, with a button straight to Ambient settings.

Only the Phone (3) and the Phone (4a) Pro are supported — the app refuses to run without a Glyph
Matrix.

### Turn off an idle GlyphWorks toy

In **Settings → App settings → Turn off inactive toys**, choose 10 seconds, 30 seconds,
or 1 minute. The default, **Never**, keeps the existing always-on behavior.
When the time runs out, GlyphWorks releases the matrix. Nothing OS’s Glyph settings and
other carousel toys are unchanged. Press the Glyph Button (or the captured Essential Key)
once to wake the toy, then press again to use it. Selecting GlyphWorks again in the
system carousel or selecting a toy in the app also wakes it.

Choose **Off until enabled again** to turn GlyphWorks off immediately. It stays off across
restarts, button presses, previews and timer alarms until you choose another option here.
Timer alarms still sound.

### The Nothing OS 5 look

Settings has a **Nothing OS 5 look** switch. On, the app follows the Lucent design: translucent
surfaces, wallpaper colours from Material You, Nothing's switches and radio buttons, and Geist for
body text. Titles stay NType 82 either way.

It turns itself on the first time it sees Nothing OS 5, and once only — turn it off and it stays
off, through any later update. On Nothing OS 4 it starts off, and you can still switch it on.

## Build it

JDK 17, Android SDK platform 37, your SDK path in `local.properties`.

```sh
./gradlew :app:assembleGithubDebug      # debug APK
./gradlew :app:assembleGithubRelease    # release APK
./gradlew :app:testGithubDebugUnitTest  # tests
adb logcat -s GlyphWorks                # everything logs under one tag
```

There's a second flavour, `play`, which ships without the design assistant and the update checker.
[`docs/TECHNICAL.md`](docs/TECHNICAL.md) covers that, the tests, releases and the code layout.

## Privacy

Weather is optional in both builds. When enabled and in use, it sends approximate coordinates to
[Open-Meteo](https://open-meteo.com/) over HTTPS; the provider also receives your IP address.
Notification counting stays on the phone and never reads notification text. There are no ads,
analytics, or crash-report uploads.

The GitHub build also checks GitHub Releases for updates and includes an optional design assistant
that sends your prompts and selected design inputs to OpenAI. Those two features are absent from
the Play build. Both builds now have internet permission for Weather. See the
[privacy policy](docs/privacy.md) for permissions, local caching, and provider retention.

## Contributing

Issues and PRs welcome. I daily drive a Phone (4a) Pro and only test there, so Phone (3) reports are
especially useful.

## License

[AGPL-3.0](LICENSE)

Geist is © The Geist Project Authors, under the [SIL Open Font License 1.1](app/src/main/assets/licenses/geist-ofl.txt).
