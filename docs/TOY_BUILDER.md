# Toy builder

The Toy builder makes small interactive toys for the 13×13 matrix: pixels, animations and a little
logic ("when the button is pressed, move the cactus"). Toys are files on the phone and play on the
Glyph Matrix as entries in the toy feed.

The first time you open Toy Builder, tap **Start tutorial** to draw a spaceship and make it move
with a button press. You’ll practise on a temporary toy. You can run it again from
**Tutorials → Build your first Glyph Toy**.

- **Build:** Open **Your toys and designs**, tap **+**, choose **Toy** in **New design**, enter a name and tap **Create**. To edit an existing toy, tap its preview.
- **Edit:** Use **Switch to code** or **Switch to blocks** to change views. **Custom frames** opens the
  frames and animations sheet. Press and hold a frame or animation to delete it. Artwork still in
  use by an animation or a block can’t be deleted until you remove the reference.
  Code saves when you leave it and updates the blocks. If a change can’t be saved, choose **Edit**
  to fix it or **Exit without saving** to keep the last valid code. Tap **Apply** to check and save
  without leaving Code.
- **Move a block:** Hold it until you feel a tap, then drag. The line shows where it will land.
  Drop on an **If** or a loop to move inside, or on **+ Add Action** to go last in that branch.
  Drag toward the left edge to move out a level. Hold near the top or bottom to scroll.
  Children move with their parent. **Undo** reverses the whole move.
- **Skip a block:** Open its ⋮ menu and choose **Disable**. Crossed-out blocks stay editable but
  don’t run or request data. **Enable** restores the whole block except for children you disabled
  separately. You can also disable a whole event, an **Else if** or an **Else**.
- **Preview:** Tap the eye to show or hide the live corner preview. Tap the preview to enlarge it and use **Press** or **Restart**. Tap the percentage beside Play to see **Toy size**.
- **Play:** In the library menu, **Add to Glyph Toys** puts the toy at the end of the rotation. On its Glyph Toys card, tap **Play on Glyph** to select it. Switching it off skips it in the rotation; **Remove** takes it out of Glyph Toys but keeps the original in your library.
- **Where the code is:** `toyengine/` (engine, format, editor state, UI). The builder works in both builds.

## Getting data onto the matrix

Open **USD to EUR** and tap **Switch to code**. It reads `rates.EUR` from
[Frankfurter](https://api.frankfurter.dev/v1/latest?base=USD&symbols=EUR). To see how many
pounds you get for a dollar instead, change `EUR` to `GBP` in **both** the URL and the field name.
Tap Play and review the website. Once you allow access, the toy requests the rate in previews and on the matrix. Until then the preview uses example data.

In Blocks, add **Show Number** and tap **Number** under **Value to show**.

- **Web JSON:** Paste a public HTTPS URL and tap **Load fields**. Search the reply and tap the field you want, or type the path yourself. Loading sends the URL to that site once. It doesn’t approve future requests.
- **System data:** Search for what you want to show. Try **media volume**, choose **Stream volume**, then **Media (3)**. Or search for **battery saver** and pick the on/off reading. The builder fills in the Android path and gives you the right kind of fallback. Searching doesn’t read your data.

**System data** and **Web JSON** show previously approved values automatically. For a new phone
reading, tap **Preview value** to check it once. Refresh to sample it again.
For example, `android.os.BatteryManager.getIntProperty(4)` reads the remaining battery percentage.
If Android denies access or has no reading, the editor tells you instead of showing the fallback as real data.

Choose what to use if the reading isn’t available, then tap **Apply**. The media volume example looks like this:

```python
def on_tick():
 show_number(system_read("android.media.AudioManager.getStreamVolume(3)",-1),0)
```

This is Android’s volume step for music, not a percentage. The **same field** accepts plain words, a reading key like `cell.bars`, a class such as `android.media.AudioManager`, or a complete API path. Type `android.media.AudioManager.get` to filter by method. Tap **More** or **Show all** to expand the list. **Android API reference** opens the [Android class index](https://developer.android.com/reference/classes); the class name opens its documentation. Not every Android method is a supported read.

**GlyphWorks readings** are named values the app calculates, listens for or fetches for you. They are **not** Android namespaces. Open **Phone readings reference** in System data for the source, units, permissions and examples for each key. You can pick a reading from the page. The [standalone reference](../app/src/main/assets/phone-readings.html) also works offline: open the downloaded HTML file in a browser.

- `show_number(value, decimals)` rounds to 0, 1 or 2 decimal places. It drops decimal places to fit and shows four digits on two rows. If even the whole number won’t fit, it scrolls with the selected precision.
- **Show Text** scrolls a message from right to left on repeat, even if it’s short. Type a message or tap **Text** to choose a variable, **Join text**, **System data** or **Web JSON**. Choose a reading that returns text, with a text fallback.
- `system_read("android.telephony.TelephonyManager.getSignalStrength.getLevel",-1)` reads Android’s signal level, 0 to 4. `system_read("cell.bars",-1)` gives 1 to 5 bars for the active data SIM. They can refer to different SIMs. Both examples use −1 for a missing reading.
- `system_read("weather.temperature_c",-999)` uses the **Weather** settings and Open-Meteo. The **Local Weather (°C)** example displays a cloud until the first reading arrives. The toy doesn’t need to know your coordinates.
- `system_read("android.os.PowerManager.isPowerSaveMode",False)` reads a public Android system service. See [query syntax](TECHNICAL.md#toy-builder-asking-the-phone).
- `web_json("https://api.frankfurter.dev/v1/latest?base=USD&symbols=EUR","rates.EUR",-1)` reads a number from the latest reply. Use dots for nested fields and zero-based array positions, e.g. `items.0.price`.

The last argument to either read is what you get while waiting, when permission is missing,
or when the result doesn’t match the type you asked for (number, text or True/False).
Read again in `on_tick()` or a loop. Checking the value again doesn’t send another request.

For example, show the phone model as soon as it’s available:

```python
def on_tick():
 show_text("Model: "+system_read("android.os.Build.MODEL","?"))
```

Repeats leave the display clear for half a second before the message starts again.
Repeating the same text or scrolling number doesn’t restart it. Scrolling uses the animation
layer beneath polygons, so `anim_done()` stays false. Show a different message, number, frame
or animation to replace it, or use `show_text("")` to clear the layer.

Applying an Android query in Blocks or saving it in Code allows that query for this toy.
It doesn’t grant Android permissions. Queries already in a downloaded toy, queries added
by the assistant and website requests still need your approval. If you select a toy with
the phone key while GlyphWorks is in the background, open the app to review the request.

To review or revoke access, go to
**Your toys and designs → ⋮ → Toy data access**. URLs are part of the toy file. **Don’t put
passwords or API keys in them**, especially if you’re going to share the toy.

## Build a toy with the assistant (GitHub version)

Open the toy assistant from the chat bubble in the top bar. The first time you use the assistant, review
what goes to OpenAI and sign in. It uses the same account and model as the design editor.

Try “Draw the phases of the Moon. Show the next one on each press.” Tap the preview in
the chat and use **Press** to try it. Want to change the order? Ask in the same chat.
You can also attach a picture for the assistant to turn into a frame.

To find **one value** without asking for a whole toy, open **System data → Ask assistant**.
Your search becomes an editable question. Try “How loud is my alarm?” Tap **Find reading**
to send the question and API metadata, not your toy or live readings. The assistant can fill
in a supported getter, field or GlyphWorks reading. Review the source, argument and fallback,
then tap **Apply** or go back to discard it. This lookup isn’t added to your chat.

Try “Show my media volume as a number and keep it up to date.” The assistant can look up
supported Android getters and write the `system_read` calls for you. It checks the names,
arguments and fallback types without reading your volume. Once you allow **Toy data access**,
the corner and enlarged previews use the approved Android queries and web fields automatically.
New assistant queries and changes to a URL or field require another review. The assistant never receives the results.
For a one-time check instead, enlarge the preview, tap **Preview phone values**, review the API
paths and tap **Read once**. Closing the enlarged preview or leaving the app discards that snapshot.

The assistant can change the code, frames and animations in one edit. It checks the size
and runs a short simulation with a button press before applying the edit. Use **Undo AI
change** in chat or **Undo** in the builder to go back one edit. **Redo** brings it back.
Resetting the conversation leaves the toy as it is.

## The toy format

One compact JSON object, at most **5,120 bytes of UTF-8**. The same bytes are what the editor
measures, what the gallery stores and what the database's size check counts.

```json
{"v":1,"author":"you","modified":1793717220,
 "framedata":{"dino":{"pixels":[43,44],"brightness":{"default":50,"30":[43]}},"dino2":{"pixels":[45]}},
 "animation":{"run":{"frames":["dino","dino2"],"dif":0.3,"loop":false}},
 "code":"def on_start():\n play_anim(\"run\")"}
```

- `pixels` are cell ids `0..168` (`id = y*13 + x`). `brightness.default` is `0..100` (100 if absent);
  `"30":[43]` sets pixel 43 to 30 %.
- `dif` is the step delay in seconds. `loop` is true unless it says `false`.
- Defaults are left out, ids are sorted, key order is fixed: equal toys are equal bytes.

Use **Export to a file** in the toy’s library menu to save the toy's title and this entire
payload in a [versioned `glyph.toy` envelope](glyph-design-format.md#11-interactive-toys-glyphtoy).
To send the same JSON directly, open the toy’s ⋮ menu in **Your toys and designs**, choose
**Share**, then pick a receiving app in Android’s share sheet.
**Import a design** creates a new local copy, even if you already have the original. Animation
designs imported with the same button stay animations; they aren't converted into builder scripts.

## The code

A small Python subset (polygons are written `poly(…)` in code), stored minified (one space per indent). The editor writes it; nobody has to.

```python
def on_start():
 d=poly((2,10),(2,12))
 poly((14,10),(14,12),tag="cactus")
def on_tick():
 for c in polys("cactus"):
  c.move(-1,0)
  if c.collided_with(d):
   stop()
```

In Code, put `#` after the indentation on every line of a block you want to disable.
Include its `elif` and `else` branches. An extra `#` keeps a child disabled when you restore
the parent. In this example only `show_text` runs. Remove one `#` from each commented line
to restore the condition and the number, leaving the wait disabled.

```python
def on_start():
  #if charging():
    #show_number(battery(),0)
    ##wait(1)
  show_text("Ready")
```

If you disable the last action in a body, the editor inserts `pass` to keep it valid.
An incomplete block or an unmatched `else` reports the line to fix. Trailing notes are still
discarded when saving. A `#` inside a quoted message is part of the text.

- Hooks: `on_start`, `on_press`, `on_tick`. All share one variable scope.
- `while every(0.5,cond):` **holds** the branch until `cond` is false; `while every_bg(0.5,cond):` runs in
  the **background** and the steps below carry on. Intervals are at least 0.05 s; a Hold loop is cut off
  after 10,000 steps; `stop()` ends every loop. A background loop needs a `stop()` or an exit condition.
- Questions about the phone (no arguments): `shaken()` (true once per shake), `tilt_x()`, `tilt_y()`,
  `tilt_z()`, `heading()`, `light()`, `battery()`, `charging()`, `now_hour()`, `now_minute()`, `now_second()`,
  `elapsed()`; plus `abs`, `min`, `max`. They only read; a toy cannot change anything on the phone. See
  [TECHNICAL.md](TECHNICAL.md#toy-builder-asking-the-phone).
- `wait(sec)` pauses just this branch, then carries on below it (at least 0.05 s, at most an hour).
- `game_mode(True)` takes the Essential Key for the toy: every short press goes to it, instantly, and changing
  toy takes **two long presses**. `game_mode(False)` gives it back. Use it for games.
- `poly((x,y),…)` is a dot or an open polyline (repeat the first point to close it); `obs.x`, `obs.y`,
  `obs.collided`, `obs.move`, `obs.set_pos`, `obs.collided_with`, `obs.destroy`. Coordinates are clamped
  to ±1024, off-screen parts are clipped, the circular mask applies only at output.
- The 5 KB limit is for storage. At playback, the interpreter also limits work per callback, string
  growth, pending tasks and drawing work. A toy that exceeds a runtime limit can stop without
  blocking other toys. If a toy hits a limit, simplify the work it does in one hook.

