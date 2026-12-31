# Use GlyphWorks with Tasker or Key Mapper

For play/pause, open **Toy settings** in **Now Playing** or **Music Visualizer** and turn on **Play or pause on a single press**. The switch applies to both toys. You don’t need Tasker. In Ambient, the shortcut only applies while the visualizer is on the matrix. Once your background returns, pressing the key changes backgrounds again.

## Let your mapper own the Essential Key

Choose **Settings → Toy controls → Tasker only**, then **Apply**. During setup, **Use Tasker instead** opens the same picker. This turns off GlyphWorks’ accessibility service and lets any installed app send toy commands. You still need to configure your mapper and select GlyphWorks as your always-on toy in Nothing OS.

Set up the physical key in the mapper that can already detect it on your phone. For example, when audio is playing, run your existing media action; otherwise send `TOY_ACTION` to GlyphWorks. This arrangement leaves the key with one mapper at all times. Tasker’s **Send Intent** action sends the command; it doesn’t by itself detect hardware keys. You can also send commands from a Tasker task or shortcut with no key binding at all.

To keep GlyphWorks handling the key most of the time, choose **GlyphWorks and Tasker** instead. When your music profile becomes active, send `RELEASE_ESSENTIAL_KEY`; on exit send `RECLAIM_ESSENTIAL_KEY`. These commands change GlyphWorks’ key filter, not Android’s permissions or the other mapper’s bindings. Reclaiming does not turn on a disabled accessibility service or override the **Capture Essential Key** switch.

## Send a command

In Tasker add **System → Send Intent** and set these fields:

| Field | Value |
| --- | --- |
| Action | `space.linuxct.glyphworks.action.TOY_ACTION` (or another action below) |
| Package | `space.linuxct.glyphworks` |
| Class | `space.linuxct.glyphworks.automation.ToyCommandReceiver` |
| Target | **Broadcast Receiver** |

Leave category, data and extras empty. In other automation apps, choose an **explicit broadcast** with the same package, class and action. The receiver doesn’t open the app or need the GlyphWorks accessibility service.

Each action starts with `space.linuxct.glyphworks.action.`:

| Suffix | Effect |
| --- | --- |
| `TOY_ACTION` | Perform one press on the active toy. In the blinking picker, preview the next toy instead. |
| `NEXT_TOY` | Move directly to the next enabled toy, including when double-press is configured to open the picker. |
| `OPEN_TOY_MENU` | Open the blinking picker without changing your normal double-press setting. Use `TOY_ACTION` to move through it and wait for the displayed selection to be saved. |
| `RETURN_TO_DEFAULT` | Leave the picker or toy and return to the first enabled toy in your saved order. |
| `RELEASE_ESSENTIAL_KEY` | Stop capturing the physical key, without turning off the toy on the matrix. |
| `RECLAIM_ESSENTIAL_KEY` | End that temporary handoff. GlyphWorks only captures again if you still use its service and capture is enabled. |

For example, to try **Next toy** from a computer connected over ADB:

```sh
adb shell am broadcast -n space.linuxct.glyphworks/.automation.ToyCommandReceiver \
  -a space.linuxct.glyphworks.action.NEXT_TOY
```

A toy command follows the same wake rules as the physical key. If the toy has timed out, the first command wakes it; send another to act. Commands don’t take the matrix away from an editor preview or override **Off until enabled again**.

**Access:** Commands are off by default. Either Tasker option allows any installed app to issue these commands. The receiver doesn’t accept toy files, code or arbitrary key events, and doesn’t return your data. To revoke access, choose **GlyphWorks only** or **Neither**. The latter also leaves the accessibility service off.
