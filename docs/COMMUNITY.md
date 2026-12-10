# Community gallery

The GitHub build can browse, install and share 13×13 toys and animations. The Play build has no
gallery client. Building or playing a toy locally does not require the service.

## Point a build at your server

Deploy [glyphworks-backend](https://github.com/linuxct/glyphworks-backend) behind HTTPS. In the
Android repository's `local.properties`, set `glyphworks.galleryUrl=https://gallery.example.org`
to your own URL, **without** `/v1`. Alternatively set `GLYPHWORKS_GALLERY_URL` when running Gradle.
The release workflow reads the GitHub Actions repository secret of the same name. With no URL
the Community tab stays offline.

If you enable Turnstile on the server, allow the gallery hostname in Cloudflare and supply its public
site key as `glyphworks.turnstileSiteKey` or `GLYPHWORKS_TURNSTILE_SITE_KEY` when building the app.
For releases, set `GLYPHWORKS_TURNSTILE_SITE_KEY` as an Actions repository secret. This is the
**public site key** shipped in the GitHub APK; the matching **verification secret is server-only**.
Official releases target `https://glyphworks.fosc.cloud` and require this key. An absent key is
supported for self-hosted galleries without Turnstile; a nonempty malformed key fails the build.

## What users can do

- Open Community to browse without an account. Tap the magnifier next to the filters to search;
  tap **Close search** to clear the query without changing the selected filter. Gallery thumbnails are still images.
  Tap a toy or animation to start its on-screen preview when the file loads. **Restart** plays it
  from the beginning; interactive toys also have a **Press** button. Closing the preview or leaving
  the app stops playback. Previewing doesn’t install anything or use the phone’s Glyph Matrix.
  Choose **Install** to add a copy to **Your toys and designs**.
- Tap the **up arrow** in Community to pick something to upload, or upload it directly from its
  **⋮** menu in **Your toys and designs**. Sharing creates an anonymous login. Each toy is at most
  5,120 bytes; one owner can submit five new entries and five changed replacements per rolling 24 hours.
  Every new or changed submission
  starts **pending**, including changes to a previously approved item: its old listing and file
  are no longer public. The server queues the full file and listing for a private moderator chat
  on Telegram. If review is offline, they stay pending.
  When an existing gallery upgrades to moderated sharing, older listings also go offline for review.
- **Accept** makes that version public. **Hide** keeps it on the server without a public listing or
  download. Open your **profile** at the top right of Community to see your submissions and their
  status, replace one, or delete it. While a submission exists, use **Replace** rather than uploading
  the same local item again. After deletion you can upload it again. Deleting doesn’t refund quota
  or recall copies already installed or sent for review.
  Earlier versions didn’t send a local item ID. If you edited or renamed an item shared with one
  of those versions, choose **Replace** on the old submission to link it to your local copy.
- Tap the **pencil** in your profile to choose or change your unique username. Without one, the
  gallery shows Anonymous. An author credit embedded in the toy file is not proof of who published it.
  Saving your username also fills **Settings → Creator name** if it is blank. If you already have
  a username, opening Community fills a blank Creator name once after the update. Neither action
  replaces an existing creator name or changes the credit on existing designs.
- Keep your recovery code private. After reinstalling, open your **Community profile**, tap the
  **Recovery code** icon, and choose **Restore** on the **same server** to reclaim your shares.
  A transfer removes the old login's control and is allowed once per seven days. The app does not
  send credentials to a different gallery.
- Report inappropriate or broken shares from their detail view. The gallery sends the title, listing
  ID and reason to its operator’s private Telegram chat when configured. Reporting does not hide a
  share, and neither the publisher nor other users see your report.

This API replaces the earlier Supabase prototype. The two services do not share accounts, recovery
codes or listings; changing the URL is not a data migration. Existing operators should export any
content they need before retiring their old server. Local toys and designs are unaffected.
