# Privacy Policy — GlyphWorks for Nothing

Last updated: December 30, 2026.

Applies to **GlyphWorks for Nothing** (`space.linuxct.glyphworks`) as distributed on Google Play and
GitHub. The Community gallery described below is available only in GitHub builds that include it.

GlyphWorks is an independent, noncommercial, open-source app under AGPL-3.0. It has no advertising,
analytics, or crash-report uploads. Weather and optional online toy data use the network in both builds. The
GitHub build also includes the features described under [GitHub builds](#github-builds).

## Weather and location

The **Compass** uses approximate location to correct magnetic north to true north. **Solar Path**
uses it to calculate sunrise and sunset on the phone. These two features read an existing Android
location and do not send it anywhere. Without access, Compass uses magnetic north and Solar Path
uses a nominal 06:00/18:00 day.

**Weather** is off until you enable it. When enabled and in use, it obtains approximate location and
sends latitude and longitude, rounded to two decimal places, to **Open-Meteo** over HTTPS to request
current weather. Open-Meteo also receives your IP address as part of that connection. Requests do
not include a name, account, advertising identifier, notification data, or device identifier.

Open-Meteo's free API privacy terms say that it may retain IP addresses for technical purposes and
that its troubleshooting logs may include coordinates. It says those logs are deleted after
90 days. This retention is controlled by Open-Meteo; clearing GlyphWorks' local cache does not
delete provider logs. See [Open-Meteo's terms and privacy policy](https://open-meteo.com/en/terms).

GlyphWorks requests **approximate location**, not precise location. With the separate optional
**Allow all the time** grant, Weather can follow location changes while the phone is locked or
showing AOD. With foreground-only access, location updates while the app is visible, and Weather
can refresh for that last location while locked. Android may delay background updates in deep idle.

While needed, weather refreshes about every 15 minutes and after a meaningful location change.
The most recent rounded coordinates and weather observation are cached in app-private,
credential-protected storage, unavailable before the first unlock and excluded from Android backup.
Weather observations expire after two hours. The app stops unnecessary requests and location
updates when Weather is no longer in use. A manual refresh in settings can request an update.

Turning Weather off or revoking approximate-location access clears its cached location and weather
when the app observes the change. Switching device location off stops location-based requests and
leaves the previous weather marked stale until expiry. You can change permissions in Android's
app settings or remove all local app data through Android's storage settings.

Weather data by [Open-Meteo](https://open-meteo.com/), under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Notification access

The **Notifications** toy, its Ambient background, and **Now Playing** use Android's optional
notification-listener access. This is separate from permission to post the Timer's own notifications.

The listener receives notification events from Android. GlyphWorks extracts only the opaque
notification key, grouping information, and metadata needed to identify dismissible, ongoing,
foreground-service, and media entries. It keeps that metadata only in memory to calculate the
number shown on the Glyph Matrix. It does not read titles, message text, or notification actions;
store notification data on disk; transmit it; or log notification payloads.

Android provides outstanding notification entries, not a reliable per-app unread-message count.
GlyphWorks excludes ongoing services and media controls, and avoids counting a group summary
alongside its children. The display shows 0–9, then 9+. It never dismisses, snoozes, or marks
notifications read. Disconnecting or revoking notification access clears the in-memory state and
shows an unavailable state instead of zero. Reconnection rebuilds the count from active notifications.

Only while Now Playing is active on the Glyph Matrix, GlyphWorks uses the same listener grant
to observe Android media sessions. It reads playback state and the playing session’s title and
artist, not notification text or microphone audio. These details can appear on the back of your
phone while locked. They are never logged, saved or transmitted. Leaving the toy or disconnecting
the listener ends observation; no listening history is kept.

If you enable **Play or pause on a single press** in Now Playing or Music Visualizer, the shortcut
works in both toys and while Ambient shows the visualizer. With notification access, GlyphWorks
checks playback state on each press to control the active player directly. This doesn’t require
track details. Without access or a suitable session, it sends Android a play or pause key instead.

## Microphone

The Music Visualizer and music-reactive Ambient layer analyse the phone's **output mix** using
Android's `android.media.audiofx.Visualizer`. Frequency magnitudes become bar heights on the matrix.
Audio is processed locally and is not recorded to a file or transmitted. The capture engine
releases itself after five seconds without a poll. Denying permission leaves the idle pattern.

Android requires `RECORD_AUDIO` for `Visualizer` and `MODIFY_AUDIO_SETTINGS` to attach it to the
output mix. GlyphWorks does not change audio settings. Android accounts for this through the
microphone app operation, so the privacy indicator can appear and background restrictions apply.
The input is audio already playing on the phone, not sound from the room; GlyphWorks does not use
`AudioRecord` or `MediaRecorder`. The Timer uses `RingtoneManager` for its chime.

## The Essential Key and accessibility service

The accessibility service receives hardware key events so it can recognise Essential Key presses,
including while locked or on AOD. It consumes recognised presses to control toys. Its
`canRetrieveWindowContent` setting is false, so it cannot retrieve your screen contents.

By default, it also receives window-state events scoped to Essential Space and Essential Recorder
(`com.nothing.ntessentialspace`, `com.nothing.ntessentialrecorder`). If one opens within three seconds
of a captured press, the service closes it once using Back when unlocked or Home when locked.
This is disabled when key capture is off. The service is declared `isAccessibilityTool="false"`.

Press counts are held in memory to choose toy actions. Local Android diagnostic logs include
hardware key codes, click counts, toy actions, and service events; they are not uploaded by
GlyphWorks. The service does not use accessibility information for advertising or profiling, or
send it with weather requests. You can disable it in Android's Accessibility settings.

In **Settings → Toy controls**, **Tasker only** turns off the accessibility service, while **GlyphWorks and Tasker** keeps it available. Either option lets any installed app send the [documented toy and key-handoff commands](AUTOMATION.md). No account is involved and the receiver does not return your toy files or playback information. Choose **GlyphWorks only** or **Neither** to block external commands.

### Optional AI app icons

The standalone **AI App** toy and the **AI app open on Glyph** overlay in Ambient have separate
opt-ins, both off by default. When either is on and **Capture Essential Key** is enabled, the
GlyphWorks accessibility service receives window-state events from all apps so it can
detect both entering and leaving a supported app. While the phone is unlocked, the feature checks
the event's package name. Only for the shared Google app does it also check the reported window
class, to distinguish a known Gemini window from Google Search. It keeps just the current match
in memory, with no log, disk storage, history, or transmission. The service still cannot retrieve
window contents, including prompts and responses.

It indicates a reported open app window, not model activity. It recognises ChatGPT, Claude,
and Gemini windows reported under its dedicated Android package or known fullscreen Gemini
classes in the shared Google app. It does not recognise browser chatbots, ordinary Google Search,
or floating Gemini overlays in the shared Google app. Detection depends on the window metadata
Android reports, and system windows can clear the icon until the app is reported again. The match
also clears when the phone locks, the feature or key capture is switched off, or the service
disconnects. Without the enabled GlyphWorks service, including on Phone (3), no app detection
is available.

## Phone status toys

The phone status toys use the available cellular and Wi-Fi signal, ringer mode, airplane mode,
flashlight, and hotspot state to draw icons. Cellular can use optional Android Phone permission
for the mobile network type; it does not read phone numbers, call logs, or contacts. GlyphWorks
does not read Wi-Fi names or addresses for these toys. Status stays on-device, with no history or
transmission. Ambient status indicators are off by default.

## Custom toy data

Custom toys can read the clock, sensors, phone status and, if enabled, Weather as described above.
**Local Weather (°C)** uses the same Open-Meteo request and cache as Weather.

When you apply an Android query in Blocks or save one in Code, GlyphWorks allows that specific
query for that copy of the toy. This includes queries you paste into Code. Downloaded queries
and those written by the assistant still need your approval, even after you edit other parts of
the toy. Website requests always need approval. Android queries run with the app’s current
permissions. Results can appear on the back of your phone, including while locked. Only add
or approve queries you trust.

Each approved website sees your IP address, the requested URL and when the request was made.
For example, **USD to EUR** reads the latest exchange rate from [Frankfurter](https://frankfurter.dev/).
Toy code can’t add readings to the URL or supply cookies or request headers. URLs can contain
identifiers chosen by the author. All declared URLs may be requested while the toy is running,
even if it doesn’t display their values. Once you allow **Toy data access**, the editor’s
corner and enlarged previews, its data fields and the selected preview in Glyph Toys can
read the same approved sources automatically. Thumbnails, community previews and assistant
checks stay offline. Loading fields from a URL manually sends a single request to that site.
It doesn’t grant the toy access.

**Preview value** checks one reading on this phone. In the enlarged toy preview, **Read once**
checks the listed Android queries and restarts the preview with those results. Neither action
grants ongoing access, contacts a website or sends the values to the assistant. The preview
discards the snapshot when you close it or leave the app.

The app keeps recent replies in memory. Approval is stored locally for that copy of the toy
and the specific queries, URLs and JSON fields you reviewed. Revoke it under **Your toys and designs → ⋮ →
Toy data access**. Sharing or uploading a toy includes its code, queries and URLs, not your
approval or the readings. Don’t include secrets in URLs.

## Designs, settings and alarms

Designs in the Create tab are `glyph.design` JSON files in app-private device-protected storage.
They contain the artwork, design name, and creator name you provide. Sharing a design or interactive
toy gives read access to a copy of that single file to the app you choose in Android's share sheet.
For toys the file includes the title, author, artwork and program. Copies prepared for sharing
are cleaned from the cache after a day. The GitHub assistant can send artwork and toy code when you use
that feature, as described below.

Preferences, including enabled toys, Ambient backgrounds, brightness and creator name, are stored
in device-protected `SharedPreferences`. Android's app storage controls let you remove local data.

The Timer schedules an exact alarm as a backstop and posts a notification when it finishes.
Timer data stays on the device.

## Permissions in both builds

| Permission or access | Why |
|---|---|
| `com.nothing.ketchum.permission.ENABLE` | Draw on the Glyph Matrix through Nothing's SDK. |
| Accessibility service (`BIND_ACCESSIBILITY_SERVICE`) | Recognise Essential Key presses, dismiss the related Essential pop-up, and optionally show a supported open app in Ambient using window-event package names and known Gemini window classes. Cannot retrieve screen content. |
| Notification access (`BIND_NOTIFICATION_LISTENER_SERVICE`) | Count outstanding dismissible notifications and show the current track and artist locally. Optional. |
| `RECORD_AUDIO` | On-device output-mix analysis for the visualizer. Optional. |
| `MODIFY_AUDIO_SETTINGS` | Required by Android to analyse the output mix; no audio settings are changed. |
| `ACCESS_COARSE_LOCATION` | Compass declination, Solar Path and optional Weather. |
| `ACCESS_BACKGROUND_LOCATION` | Follow approximate-location changes for Weather while locked or on AOD. Optional and granted separately. |
| `INTERNET` | Request Weather from Open-Meteo and approved online toy data in both builds; also used by the GitHub-only features below. |
| `ACCESS_NETWORK_STATE` | Read Wi-Fi/cellular connection state for the connection-status background and network availability. |
| `POST_NOTIFICATIONS` | Post Timer notifications; the GitHub build can also post update notices. Optional. |
| `SCHEDULE_EXACT_ALARM` | The Timer's backstop alarm. Optional. |
| `VIBRATE` | Haptic feedback for recognised key presses. |

Weather needs internet permission in the Play build from 3.3.0 onward. Statements about older
releases having no network access do not describe this version. The manifest and source for each
release are available in the repository.

## GitHub builds

The GitHub build includes three additional network features whose code is absent from the Play build:

- The **assistant for designs and toys** uses your OpenAI account. When you send a message,
  OpenAI receives your prompt, recent conversation and any images you attach over HTTPS.
  The assistant can read the open design or toy, including its code, frames and animations.
  For Android API lookups, OpenAI receives matching public API names, argument signatures and
  return types, not the values on your phone. The lookup does not run the getters.
  Toy previews use simulated sensor readings. GlyphWorks keeps a local conversation for each
  design or toy. Reset the chat or delete the item to remove that copy. Attached images are
  left out of the saved conversation. Review the setup information and
  [OpenAI's privacy policy](https://openai.com/policies/privacy-policy/) before using it.
- The **update checker** requests release information from GitHub's Releases API, normally once a
  day, and can download a release you choose. GitHub receives the request and your IP address;
  see [GitHub's privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement).

- The **Community gallery** contacts its server when you open Community or choose to upload a library
  item. Browsing your local library on its own does not contact the gallery. Browsing the gallery
  and installing need no account. The gallery operator receives your request for listings or files, search text and
  IP address. **Sharing, deleting and reporting** use an anonymous identity (a random ID, no name or email).
  If the operator enables Cloudflare Turnstile, creating an identity opens a web view that sends Cloudflare
  your IP address and basic browser signals. The login and a random **recovery code** made when you first
  share are kept on your phone and are not backed up.
  The code is sent over HTTPS to the configured gallery to register or restore ownership. The database
  stores its hash; the code is never part of a toy or listing.
  When you upload, the server also receives the local item’s ID to prevent duplicate submissions
  by the same owner. This ID is not a device identifier and isn’t shown in public listings.
  When you submit a new or changed toy or animation, the gallery queues the **complete file**
  (including its artwork, code and embedded author), title, item type, listing ID and anonymous
  owner ID for review. The gallery sends them through the Telegram Bot API to the operator’s private
  moderator chat; both Telegram and the moderator receive them, even if the submission is never
  published. See
  [Telegram’s privacy policy](https://telegram.org/privacy). An existing gallery that upgrades to
  moderation also takes its earlier listings offline and queues those submissions for the same review.
  Until a moderator accepts that version, the gallery does not publicly list it or serve its file.
  An accepted submission’s file, title, optional username and listing time are public. Editing it
  removes it from public view pending a new decision. A hidden submission stays on the server;
  its owner can view its status, replace it or delete it. Deleting removes the listing but does not
  cancel a queued notification: its file stays in the delivery queue until Telegram acknowledges it.
  Deleting cannot recall installed copies or the moderator’s Telegram copy. When you report a share,
  the gallery stores its ID, your anonymous account ID and the reason you chose. With Telegram
  moderation enabled, the gallery sends the listing title, listing ID and reason to the operator’s
  private Telegram chat, including reports still on file when the operator enables this feature.
  The notification does not include your account ID. Reports are not public.

These requests are separate from local notification counting and optional Weather.

## Changes and contact

Material changes are published here with an updated date. The history of this policy is public.

- Email: **glyphworks@linuxct.space**
- Source code, AGPL-3.0: **https://github.com/linuxct/glyphworks**

GlyphWorks is an independent project. It is not affiliated with, endorsed by, or connected to
Nothing Technology Limited.
