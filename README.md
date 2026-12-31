<p align="center">
  <a href="docs/designs/liftoff.json"><img src="art/liftoff.gif" width="520" alt="GlyphWorks. Liftoff playing on an illustration of the Nothing Phone (4a) Pro’s Glyph Matrix."></a>
</p>

# GlyphWorks

I kept seeing people over at [r/NothingTech](https://www.reddit.com/r/NothingTech/comments/1vsqjsj/glyphworks_for_nothing_glyph_toys_for_all_nothing/) asking whether it’d be possible to play with Glyph Toys on the **Nothing Phone (4a) Pro**, just like on the **Phone (3)**.

Well, the (4a) Pro is missing the Glyph Button, but it does have an **Essential Key**. So I made GlyphWorks to let you use that key to switch between Glyph Toys and interact with them, even with the phone locked.

And since we now have a button, how about playing Snake on the back of the phone? 😉

**[Get it on Google Play](https://play.google.com/store/apps/details?id=space.linuxct.glyphworks)** · **[Download the APK from GitHub](https://github.com/linuxct/glyphworks/releases/latest)**

Both versions are free and open source. The GitHub APK (`glyphworks-<version>.apk`) also includes [Community](docs/COMMUNITY.md), an optional assistant for designs and toys and an update checker.

**Only the Phone (4a) Pro and Phone (3) are supported.** On the Phone (3) you can use its Glyph Button directly.

Using a custom ROM on one of those phones? If it supports Nothing’s Glyph Matrix SDK but GlyphWorks doesn’t show up on Google Play, use the GitHub APK.

<p align="center">
  <a href="art/screenshots/dino.png"><img src="art/screenshots/dino.png" width="29%" alt="Dino Run jumping over a cactus, between Ambient and Weather in Glyph Toys"></a>
  <a href="art/screenshots/liftoff.png"><img src="art/screenshots/liftoff.png" width="29%" alt="Editing the first frame of Liftoff on the Phone (4a) Pro’s 13 by 13 grid"></a>
  <a href="art/screenshots/community.png"><img src="art/screenshots/community.png" width="29%" alt="Previewing Liftoff before installing it from Community in the GitHub version"></a>
</p>

## How does it work?

As far as Nothing OS is concerned, GlyphWorks is **one** always-on Glyph Toy. Within GlyphWorks you have [29 to choose from](docs/TOYS.md), plus any you make yourself.

- In **Dino Run**, tap **Play on Glyph**, turn your phone over and press the key to start. Press again to jump over the cacti. When you hit one, your score blinks on the matrix.
- Under **Ambient → Toy settings**, pick the clock, your notification count and [the weather](art/screenshots/weather.png). Switch between them with the key or let them alternate every 15 seconds. Enable **Show charging wattage** in **Battery settings** to see how much power the phone is drawing when plugged in.
- **Now Playing** scrolls the song title and artist across the matrix. If you prefer the music visualiser, Ambient can switch to it when you play music.

These screenshots are from my (4a) Pro. GlyphWorks follows the phone’s light and dark themes. If you’re still on Nothing OS 4, you can also enable **Nothing OS 5’s Lucent theme** in Settings.

## Setting it up

Select **GlyphWorks** as your always-on Glyph Toy in Nothing OS. On the **Phone (4a) Pro** there are two extra steps.

1. Enable the GlyphWorks accessibility service. If Android blocks it after sideloading, open **App info → ⋮ → Allow restricted settings** first.
2. Keep **Essential Space** and **Essential Recorder** enabled. Under **Settings → Intelligence Toolkit → Essential Key Settings**, turn **on** “Activate with single tap before use”. Under **Intelligence Toolkit → Essential Voice**, turn **off** “Activate via Essential Key”.

You can revisit the setup guide under **Settings → Initial setup**. Dino Run works without microphone, location or notification access.

Already use Tasker or Key Mapper for the Essential Key? In **Settings → Toy controls**, choose **Tasker only** to keep your shortcuts and [forward just the presses you want to GlyphWorks](docs/AUTOMATION.md). You won’t need the GlyphWorks accessibility service. For play/pause alone, open **Toy settings** in **Now Playing** or **Music Visualizer** and turn on **Play or pause on a single press**.

<details>
<summary><strong>Essential Key shortcuts, changing the order and turning the matrix off</strong></summary>

| Essential Key | Regular mode | Menu mode |
| --- | --- | --- |
| Once | Interact with the current toy | Same, or move to the next toy in the picker |
| Twice | Switch to the next enabled toy | Open the picker on the matrix, or confirm your selection |
| Three times | Go back to your first toy | Go back to your first toy |

In Menu mode you can also wait until the preview stops blinking to select it. **Tutorials → Essential Key tutorial** shows both modes. Games such as Snake can take over every short press. To change toys while playing one of those, **long-press twice**.

Press and hold a card in **Glyph Toys**, choose **Edit order** and drag your favourite to the top. Tap **Save order**. Swiping through the cards only previews them.

- To get the original key behaviour back, turn off **Capture Essential Key** in the app or use the Quick Settings tile.
- To switch the matrix off after 10, 30 or 60 seconds, go to **Settings → App settings → Turn off inactive toys**. The first press wakes it. **Off until enabled again** keeps it off until you change that setting, even if a timer goes off.

</details>

## Can I make my own Glyph Toys?

Yes! Open **Your toys and designs** and you’ll find 15 examples you can modify.

Try **Heart**. Tap the little preview in the corner, then **Press**. See how it beats twice as fast? Under **On Button Press** you’ll find the same animation playing with 60 ms between frames instead of 120. You can edit the blocks, **Switch to code**, or change the artwork under **Custom frames**.

<p align="center">
  <a href="art/screenshots/showcase.png"><img src="art/screenshots/showcase.png" width="29%" alt="Liftoff in the library alongside Rain, Snake, Hopper and other editable toys"></a>
  <a href="art/screenshots/heartblocks.png"><img src="art/screenshots/heartblocks.png" width="29%" alt="Heart’s On Button Press blocks switch between the two playback speeds"></a>
  <a href="art/screenshots/fastheart.png"><img src="art/screenshots/fastheart.png" width="29%" alt="Heart running in the toy builder with Press and Restart controls"></a>
</p>

As for **Snake**, each press turns it 90° to the right. If you’d rather have it turn left, have a look at `on_press()` in the [example](app/src/main/kotlin/space/linuxct/glyphworks/toyengine/ToySamples.kt#L164-L167). In the app, open **Snake → Switch to code** and change it right there on your phone.

To start from scratch, tap **+** and choose **Static**, **Dynamic** or **Toy**. The [toy builder](docs/TOY_BUILDER.md) can also use the phone’s sensors. Try tilting the phone with **Marble** running on the matrix.

If you’d rather have the matrix show you something useful, open **Local Weather (°C)**, **Cell Signal** or **USD to EUR**. [Here’s how to change the currency pair or put the day of the month on the matrix](docs/TOY_BUILDER.md#getting-data-onto-the-matrix).

On the GitHub version, open the toy assistant from the chat bubble in the top bar and ask it to make the change for you. Try “Make Snake turn left when I press the button”. Tap the preview in the chat to give it a go. You can [undo the whole edit](docs/TOY_BUILDER.md) in one tap.

### The rocket at the top of this page

[Download Liftoff](docs/designs/liftoff.json?raw=1) and select **Your toys and designs → Import a design**. Open it and switch between the two phones in the editor. There are two separate drawings in that one file, one for the (4a) Pro’s 13 × 13 matrix and another for the Phone (3)’s 25 × 25 matrix.

From the **⋮** menu, select **Add to Glyph Toys** to give it [its own card](art/screenshots/rocket.png), or [**Share**](art/screenshots/share.png) to send a friend the [JSON file](docs/glyph-design-format.md). That works for interactive toys too. If you’re using the GitHub version, you can also try other people’s toys in **Community** before installing them.

<details>
<summary><strong>Why does GlyphWorks ask for these permissions?</strong></summary>

The accessibility service recognises Essential Key presses and can dismiss Essential Space or Recorder if either opens as a result. It can’t read your screen. If you enable the optional ChatGPT, Claude or Gemini icons, it also receives window events from all apps to identify the foreground app. This stays on your phone.

The music visualiser needs Android’s microphone permission to analyse the audio **playing on your phone**. It doesn’t record you. Notification access lets GlyphWorks count dismissible notifications and read the track and artist from your media player. It doesn’t read your messages.

Weather is optional. It sends approximate coordinates to [Open-Meteo](https://open-meteo.com/), which also receives your IP address. Grant background location only if you’d like Weather to follow you while the phone is locked.

Custom toys can also read public APIs. You get to review the URLs and Android queries first. As with Weather, each site sees your IP address.

There are no ads, analytics or crash-report uploads. The [privacy policy](docs/privacy.md) also covers GitHub update checks, what the assistant sends to OpenAI and how Community submissions are reviewed.

</details>

## Building and contributing

You’ll need JDK 17, Android SDK Platform 37 and `sdk.dir` pointing to your SDK in `local.properties`.

```sh
./gradlew :app:assembleGithubDebug
./gradlew :app:assemblePlayDebug
./gradlew :app:testGithubDebugUnitTest
adb logcat -s GlyphWorks
```

See the [technical guide](docs/TECHNICAL.md) for signing, release builds and troubleshooting. Issues and PRs are welcome! I daily drive a Phone (4a) Pro, so if you’re using a Phone (3) I’d be particularly interested in [hearing from you](https://github.com/linuxct/glyphworks/issues).

GlyphWorks is an independent project with no affiliation to Nothing. Humans designed the app and Claude and Codex wrote the code from scratch.

[AGPL-3.0](LICENSE) · Geist © The Geist Project Authors, [SIL Open Font License 1.1](app/src/main/assets/licenses/geist-ofl.txt) · Weather data by [Open-Meteo](https://open-meteo.com/), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)
