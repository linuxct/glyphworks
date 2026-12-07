# Community gallery

The **Community** tab, a tab of its own beside Toys and Create, is where interactive toys and plain
animations made in the [Toy builder](TOY_BUILDER.md) are shared and found. It exists only in the
**GitHub** build, and **the app does not contact the gallery until you open the Community tab.**

- **Share and browse:** the Community tab. **Share** lists your toys and your animations (designs from Create).
  Anyone can filter the feed by All, Toys or Animations.
- **Username:** the Community tab has a button to choose one. It is kept on the server against the anonymous
  identity on your phone, and every toy and animation you shared shows it, including ones shared before you chose
  it. Change it and it changes everywhere, because the gallery reads the live name instead of a copy stored
  with each toy. Names are 3 to 20 letters, numbers, dots, dashes or underscores, one person per name (ignoring
  capitals), and nothing that passes for the app or its moderators. Without one, the publisher appears as
  Anonymous. An author credit inside a downloaded file does not identify its publisher.
- **Replace and delete:** only the identity that shared something can replace or delete it (the server's rules
  tie the file's folder and the row to that identity). Share under a name you have used before and you are
  offered "Replace mine" or "Share as new".
- **Install:** a toy goes to the Toy builder; an animation becomes an ordinary design in Create, which you
  can edit like any other.
- **Where the code is:** everything that touches the network (`community/`, the Community tab, the sign-in
  callback) is only in the **GitHub** build, behind a seam: `ui/CommunityFeature.kt` exists in `src/github`
  (real) and `src/play` (empty, `communityAvailable = false`). Keep the two in step.
- **Whose server:** the project's URL and publishable key are build inputs (`gradle.properties`,
  `local.properties` or the environment) and are not in the repository. A build without them shows the tab as
  "not set up" and makes no requests. Whoever builds with their own values runs, pays for and moderates
  that project; see "Who runs it" below.

## Setting up the gallery (GitHub build)

The app is built against a Supabase project you run. It ships only public values: the project URL,
the publishable key and Turnstile's site key. **Never put the `service_role` key or Turnstile's
secret in the app.**

1. **Storage:** a private bucket named `community-files` with a file size limit of `5120` bytes.
2. **Auth:** turn on *Anonymous sign-ins*, and under *Attack Protection* turn on CAPTCHA protection with
   Cloudflare Turnstile (its secret goes here, and only here). GitHub and Google are not used.
3. **Database:** apply every file in `supabase/migrations/` in filename order, or use `supabase db push`
   with the project's migration history. On an existing deployment, apply only outstanding migrations.
   If an older deployment linked two accounts to one owner, the hardening migration unlinks both rather
   than guessing which to trust. Shares are kept. Reclaim them with the saved recovery code after the
   normal seven-day cooldown.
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
a long animation exceeds 64 frames or 5 KB, trailing frames are left out and the confirmation says how many.

- **Browsing and installing need nothing.** The app reads the listing and the files with the publishable key.
- **Sharing, deleting and reporting need an anonymous identity.** The first time one is needed the app shows
  the Turnstile check, sends its answer to Supabase when it creates the anonymous user (the server verifies it),
  and keeps the session. It is refreshed in the background, so the check is a one-off.
- **Sharing** uploads the file, then creates the listing. **Deletion** must remove both. If a request fails,
  reopen Community with the same project and owner to retry; a missing listing alone does not mean the file was removed.
- **Losing the account** (clearing the app's data) no longer loses your shares, if you kept the recovery code:
  see "Owners and the recovery code" below. Without it they stay until removed in the dashboard.

### Owners and the recovery code

A toy belongs to an **owner**, not to the anonymous account. The account is only a login handle linked to the
owner, and the link can be moved.

- The first time you share, the phone makes a random **recovery code** (24 letters and numbers, 120 bits),
  keeps it in the app's private storage, and asks the server to make an owner for it. The Community tab's
  **Recovery code** button shows it with a Copy button. Keep it somewhere private.
- The server stores only a **hash** of the code, in tables nobody can read through the API (no grant, no policy).
  The code is never put in a toy file, a listing or metadata, because those are public.
- After clearing the app's data you get a new anonymous account. **Restore** takes the code, and the server
  moves the link to the new account: the old account stops being the owner, and everything you shared is yours
  again (replace, delete, your username). It can be done **once a week per owner**, enforced by the server.
- Anyone who has the code can take over your shares, so it is shown only on the Recovery code screen and is
  excluded from backups. Lose the code *and* the phone's data and the shares can only be removed from the
  dashboard; there is no other way back.
- Restore on a phone that has already shared something under a different code leaves that other owner's toys
  where they are. Restore first.
- People who shared before owners existed keep the same id (their old account id), so their files and listings
  stay theirs; the first share after the migration links them.

### What the server enforces

Row-level security and Storage policies, not the app, are the lock:

| Who | May |
|---|---|
| anyone | list toys, read toy files |
| an owner | add files to its own folder as `<owner id>/<uuid>.json` (bucket size limit: 5,120 bytes) |
| an owner | publish up to five retained new listings in a rolling 24-hour window; deletion frees a slot |
| an owner | replace or delete its own files and listings |
| an identity | report a toy **once** (`UNIQUE(toy_id, reporter_id)`), and read only its own reports |

Clients get column-level `INSERT` only on `id, title, author, path` (`toy_id, reason` for reports), so
`user_id` and `created_at` are never theirs to set.

Because an identity costs one Turnstile check, the daily limit is per identity, not per person: someone
determined can make more identities, one check at a time. Turnstile makes that slow, not impossible. If it
is ever abused, tighten the limit or add a global ceiling in the policies.

Everything the app downloads is untrusted: a listing is shown only if its path is exactly
`<user>/<id>.json`, and a file only if it passes `ToyJson.decode` (size, shape, names, ranges, and the code
must parse). Toys run in an interpreter with no filesystem or network API. They can read a fixed set of
local signals such as tilt and battery level.

### Who runs it

An official release needs a maintainer-owned project and someone responsible for costs, reports and
takedowns. Reports are in `toy_reports`. To take a share down manually, remove the object through the Storage
dashboard and remove its listing. Do not delete `storage.objects` rows directly: that can leave the bytes behind.

### Testing the policies

From the repository root, against a fresh **disposable** PostgreSQL database:

```sh
createdb toytest
PGDATABASE=toytest bash supabase/tests/run.sh
```

This is the same command CI uses. It installs a test-only Supabase schema shim, applies the migrations, and
checks the policies. Do not point it at a deployed gallery.
