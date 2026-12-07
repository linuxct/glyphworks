# Community gallery

The GitHub build can browse, install and share 13×13 toys and animations. The Play build has no
gallery client. Building or playing a toy locally does not require the service.

## Point a build at your server

Deploy [glyphworks-backend](https://github.com/linuxct/glyphworks-backend) behind HTTPS. In the
Android repository's `local.properties`, set `glyphworks.galleryUrl=https://gallery.example.org`
to your own URL, **without** `/v1`. Alternatively set `GLYPHWORKS_GALLERY_URL` when running Gradle.
The release workflow reads the GitHub Actions repository variable of the same name. With no URL
the Community tab stays offline. There is no shared default server, public API key or admin key.

If you enable Turnstile on the server, allow the gallery hostname in Cloudflare and supply its public
site key as `glyphworks.turnstileSiteKey` or `GLYPHWORKS_TURNSTILE_SITE_KEY` when building the app.
The matching **secret is server-only**. Without Turnstile there is no Cloudflare dependency.

## What users can do

- Open Community to browse or search without an account. Install toys into Toy builder or animations
  into Create. Opening the gallery does not run other people's toys.
- Share creates an anonymous login. Each toy is at most 5,120 bytes; one owner can publish five new
  entries per rolling 24 hours. Replace and Delete affect the listing and its toy together. Deleting
  does not refund the quota or recall copies that others have installed.
- A publisher can choose a unique username. Without one, the gallery shows Anonymous. An author
  credit embedded in the toy file is not proof of who published it.
- Keep your recovery code private. After reinstalling, use **Community → Recovery code → Restore**
  on the **same server** to reclaim your shares. A transfer removes the old login's control and is
  allowed once per seven days. The app does not send credentials to a different gallery.
- Report inappropriate or broken shares from their detail view. Reports go to that server's
  operator, not to GitHub or other users.

This API replaces the earlier Supabase prototype. The two services do not share accounts, recovery
codes or listings; changing the URL is not a data migration. Existing operators should export any
content they need before retiring their old server. Local toys and designs are unaffected.
