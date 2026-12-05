# Toy builder and the community

The Toy builder makes small interactive toys for the 13×13 matrix: pixels, animations and a little
logic ("when the button is pressed, move the cactus"). The **Community** tab, a tab of its own beside
Toys and Create, is where both interactive toys and plain animations are shared and found.

- **Build:** Create tab → **Open the Toy builder**.
- **Share and browse:** the Community tab. **Share** lists your toys and your animations (designs from Create).
  Anyone can filter the feed by All, Toys or Animations.
- **Username:** the Community tab has a button to choose one. It is kept on the server against the anonymous
  identity on your phone, and every toy and animation you shared shows it, including ones shared before you chose
  it. Change it and it changes everywhere, because the gallery reads the live name instead of a copy stored
  with each toy. Names are 3 to 20 letters, numbers, dots, dashes or underscores, one person per name (ignoring
  capitals), and nothing that passes for the app or its moderators. Without one, a toy shows the author name
  stored in its own file.
- **Replace and delete:** only the identity that shared something can replace or delete it (the server's rules
  tie the file's folder and the row to that identity). Share under a name you have used before and you are
  offered "Replace mine" or "Share as new".
- **Install:** a toy goes to the Toy builder; an animation becomes an ordinary design in Create, which you
  can edit like any other.
- **Where the code is:** `toyengine/` (engine, format, editor state, UI) is in both builds. Everything
  that touches the network (`community/`, the Community tab, the sign-in callback) is only in the
  **GitHub** build, behind a seam: `ui/CommunityFeature.kt` exists in `src/github` (real) and
  `src/play` (empty, `communityAvailable = false`). Keep the two in step.

## The toy format

One compact JSON object, at most **5,120 bytes of UTF-8**. The same bytes are what the editor
measures, what the gallery stores and what the database's size check counts.

```json
{"v":1,"author":"you","modified":1793717220,
 "framedata":{"dino":{"pixels":[43,44],"brightness":{"default":50,"30":[43]}}},
 "animation":{"run":{"frames":["dino","dino2"],"dif":0.3,"loop":false}},
 "code":"def on_start():\n play_anim(\"run\")"}
```

- `pixels` are cell ids `0..168` (`id = y*13 + x`). `brightness.default` is `0..100` (100 if absent);
  `"30":[43]` sets pixel 43 to 30 %.
- `dif` is the step delay in seconds. `loop` is true unless it says `false`.
- Defaults are left out, ids are sorted, key order is fixed: equal toys are equal bytes.
- `glyph.design` files import into this format (`ToyImport`); the 13×13 `bellsprout` artwork is used.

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
- `wait(sec)` pauses just this branch, then carries on below it (at least 0.05 s, at most an hour).
- `game_mode(True)` takes the Essential Key for the toy: every short press goes to it, instantly, and changing
  toy takes **two long presses**. `game_mode(False)` gives it back. Use it for games.
- `poly((x,y),…)` is a dot or an open polyline (repeat the first point to close it); `obs.x`, `obs.y`,
  `obs.collided`, `obs.move`, `obs.set_pos`, `obs.collided_with`, `obs.destroy`. Coordinates are clamped
  to ±1024, off-screen parts are clipped, the circular mask applies only at output.
- Limits that protect the phone from a shared toy: nesting depth 48, 64 background loops, 200 polys.

## Setting up the gallery (GitHub build)

The app is built against a Supabase project you run. It ships only public values: the project URL,
the publishable key and Turnstile's site key. **Never put the `service_role` key or Turnstile's
secret in the app.**

1. **Storage:** a private bucket named `community-files` with a file size limit of `5120` bytes.
2. **Auth:** turn on *Anonymous sign-ins*, and under *Attack Protection* turn on CAPTCHA protection with
   Cloudflare Turnstile (its secret goes here, and only here). GitHub and Google are not used.
3. **Database** (run these in the SQL editor, in this order; the later two can be run again safely):
   `20261204000000_toy_gallery.sql`, then `20261206000000_toy_updates.sql` (replacing your own shares), then
   `20261207000000_usernames.sql` (usernames). Until the last one is run the gallery still works and shows the
   author name stored with each toy; the username button then says the server isn't set up.

   **Database, details:** run `supabase/migrations/20261204000000_toy_gallery.sql` in the SQL editor. If you ran an
   earlier version of it (before toys had a `kind`), also run `20261205000000_toy_kind.sql`; on a fresh
   project that one does nothing. **Until this is done the Community tab says the server isn't set up**
   (the tables don't exist), and nothing can be browsed or shared.
4. **The build:** give it the project's values, from `gradle.properties`, `local.properties` (git-ignored)
   or the environment. Without them the Community tab says the gallery is not set up.

   ```properties
   glyphworks.supabaseUrl=https://YOUR-PROJECT.supabase.co
   glyphworks.supabaseAnonKey=sb_publishable_…
   glyphworks.turnstileSiteKey=0x4AAAAAA…
   ```
   or `GLYPHWORKS_SUPABASE_URL`, `GLYPHWORKS_SUPABASE_ANON_KEY`, `GLYPHWORKS_TURNSTILE_SITE_KEY`.

Turnstile's allowed hostname must include the project's own address: the check runs in a WebView whose
base URL is the Supabase URL.

### How it works

A shared item is a file `<identity>/<uuid>.json` in the bucket plus one row in `public.toys` (title, author,
the file's path, and its `kind`: `toy` or `animation`). Reports are rows in `public.toy_reports`.

Both kinds use the same compact toy file (frames, an animation, and code). An animation is a design turned
into that format when it is shared (its brightness levels and frame timing are kept; frames held longer
become repeats), and turned back into a design when it is installed. Only the 13×13 artwork is shared; if
a long animation does not fit in 5 KB the last frames are left out, and the Share confirmation says how many.

- **Browsing and installing need nothing.** The app reads the listing and the files with the publishable key.
- **Sharing, deleting and reporting need an anonymous identity.** The first time one is needed the app shows
  the Turnstile check, sends its answer to Supabase when it creates the anonymous user (the server verifies it),
  and keeps the session. It is refreshed in the background, so the check is a one-off.
- **Sharing is two steps:** the file goes in, then the listing. If the listing is refused the file is removed
  again. Deleting does the same in reverse.
- **Losing the identity** (clearing the app's data) means toys shared with it can no longer be deleted from
  that phone. They stay until removed in the dashboard.

### What the server enforces

Row-level security and Storage policies, not the app, are the lock:

| Who | May |
|---|---|
| anyone | list toys, read toy files |
| an identity | add a file to **its own folder** as `<its id>/<uuid>.json`, **5 per rolling 24 h** (bucket size limit: 5,120 bytes) |
| an identity | add a listing for a file that exists, **5 per rolling 24 h** (a trigger serialises this per identity, so racing uploads cannot slip past) |
| an identity | delete its own file and listing; nothing can be edited or overwritten |
| an identity | report a toy **once** (`UNIQUE(toy_id, reporter_id)`), and read only its own reports |

Clients get column-level `INSERT` only on `id, title, author, path` (`toy_id, reason` for reports), so
`user_id` and `created_at` are never theirs to set.

Because an identity costs one Turnstile check, the daily limit is per identity, not per person: someone
determined can make more identities, one check at a time. Turnstile makes that slow, not impossible. If it
is ever abused, tighten the limit or add a global ceiling in the policies.

Everything the app downloads is untrusted: a listing is shown only if its path is exactly
`<user>/<id>.json`, and a file only if it passes `ToyJson.decode` (size, shape, names, ranges, and the code
must parse). A toy runs in the engine's own interpreter, which has no file, network or device access.

### Testing the policies

`supabase/tests/` is plain SQL that runs on any Postgres with `psql` and raises on the first failure:

```sh
createdb toytest
psql -v ON_ERROR_STOP=1 -d toytest \
     -f supabase/tests/00_supabase_shim.sql \
     -f supabase/migrations/20261204000000_toy_gallery.sql \
     -f supabase/tests/toy_gallery_rls.sql        # last line: ALL PASSED
```

Against a real Supabase database leave out the shim. The script rolls everything back.
