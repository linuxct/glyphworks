# GlyphWorks for Nothing on Google Play

The [English listing](metadata/android/en-US/) for `space.linuxct.glyphworks` uses the
[title](metadata/android/en-US/title.txt), [short description](metadata/android/en-US/short_description.txt)
and [full description](metadata/android/en-US/full_description.txt) in this directory.

[Feature graphic](metadata/android/en-US/images/featureGraphic.png) · [Phone screenshots in upload order](metadata/android/en-US/images/phoneScreenshots/)

## Image descriptions for Play Console

| Asset | Alt text |
| --- | --- |
| Feature graphic | GlyphWorks with a rocket on the Glyph Matrix of a Phone (4a) Pro, beside a clock, weather and dice. |
| 01 | A dinosaur jumps over a cactus in the Dino Run preview. The adjoining cards are Ambient and Weather. |
| 02 | Weather shows a sun behind a cloud on the Glyph Matrix. |
| 03 | The animation editor shows Liftoff’s first frame, the timeline and the two supported phone models. |
| 04 | Liftoff now has its own card between Weather and Eyes in Glyph Toys. |
| 05 | A pixel heart in the live toy preview with Press and Restart controls. |
| 06 | The Heart toy’s On Button Press blocks change the speed of the animation. |
| 07 | Liftoff’s menu in Your toys and designs includes Share and Export to a file. |
| 08 | The dark theme in Your toys and designs, with Liftoff, Rain, Snake and other toys in the library. |

## Optional Ambient screenshot

[Ambient](alternates/08-ambient.png) shows a clock on the back of a phone. Its Play Console alt text is “Ambient previews a digital clock on the Glyph Matrix, with Dino Run next in the carousel.”

[Google Play accepts up to eight phone screenshots](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en).
To include both new images, use the dark library in slot 04 in place of the second Liftoff screenshot and Ambient in slot 08. The editor in slot 03 still shows how to draw Liftoff.

## Captures

GlyphWorks 3.9.0, Play release, Nothing Phone (4a) Pro. The originals in
[`art/screenshots`](../art/screenshots/) are 1260 × 2800 at the phone’s existing 440 dpi.
The phone was in light mode for 02, 03, 06, 07 and the Ambient alternate, and dark mode for 01, 04, 05 and 08.
Each Play layout places one complete capture at its original size on a 1890 × 3360 canvas.
Only the README uses the GitHub release’s Community preview (`community.png`).

To recreate the sequence, place Dino Run between Ambient and Weather using **Edit order**.
Import [Liftoff](../docs/designs/liftoff.json), open the first frame, then add it to Glyph Toys.
Move its card between Weather and Eyes. Open **Heart** in **Your toys and designs**, expand its
preview, press the button, then close the preview to show **On Button Press**. Return to the
library and open Liftoff’s menu. Close it and switch to dark mode for the library shot.
For the alternate, select **Ambient (background)** in light mode with the digital clock showing.

From the project root, with Node.js, NType 82, librsvg and ImageMagick installed, run

```sh
node art/play-screenshots.mjs
node art/play-feature-graphic.mjs
```

The second command also builds the animated README banner from the same Liftoff frames.
Neither command connects to the phone or publishes a listing.

## Before submitting

Check that the Play release includes the local toy builder, the combined library and file
sharing. Community, the OpenAI design assistant and in-app GitHub updates are exclusive to
the GitHub APK. Review the [privacy policy](../docs/privacy.md) against the Console’s Data
safety and permission declarations. Weather can send approximate coordinates to Open-Meteo
in both builds. The optional AI app icons expand accessibility window events to all apps.
