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
- **Preview:** Tap the eye to show or hide the live corner preview. Tap the preview to enlarge it and use **Press** or **Restart**. Tap the percentage beside Play to see **Toy size**.
- **Play:** In the library menu, **Add to Glyph Toys** puts the toy at the end of the rotation. On its Glyph Toys card, tap **Play on Glyph** to select it. Switching it off skips it in the rotation; **Remove** takes it out of Glyph Toys but keeps the original in your library.
- **Where the code is:** `toyengine/` (engine, format, editor state, UI). It uses no network and is the
  same in both builds.

## Build a toy with the assistant (GitHub version)

Tap the sparkles to the right of the eye icon in the top bar. The first time you use the assistant, review
what goes to OpenAI and sign in. It uses the same account and model as the design editor.

Try “Draw the phases of the Moon. Show the next one on each press.” Tap the preview in
the chat and use **Press** to try it. Want to change the order? Ask in the same chat.
You can also attach a picture for the assistant to turn into a frame.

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

