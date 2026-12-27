# Use GlyphWorks with Tasker or Key Mapper

If all you want is play/pause, open **Music Visualizer → Toy settings → Single press plays or pauses media**. You don’t need Tasker. On the standalone visualizer you can pause and resume. In Ambient it works only while **Show music visualizer** is on and the visualizer is actually showing. Once the background returns, pressing the key changes backgrounds again; it won’t unexpectedly restart your music.

## Let your mapper own the Essential Key

Choose **Use Tasker instead** during setup or in **Settings → Automation**, then confirm **Use external controls**. This turns off GlyphWorks’ accessibility service, stops asking you to enable it and enables incoming commands. It does **not** configure the other app. Select GlyphWorks as your always-on toy in Nothing OS as usual.

Set up the physical key in the mapper that can already detect it on your phone. For example, when audio is playing, run your existing media action; otherwise send `TOY_ACTION` to GlyphWorks. This arrangement leaves the key with one mapper at all times. Tasker’s **Send Intent** action sends the command; it doesn’t by itself detect hardware keys. You can also send commands from a Tasker task or shortcut with no key binding at all.

If you prefer GlyphWorks to handle its own keys most of the time, **don’t** choose *Use Tasker instead*. Turn on **Settings → Automation → Allow automation commands** instead. When your music profile becomes active, send `RELEASE_ESSENTIAL_KEY`; on exit send `RECLAIM_ESSENTIAL_KEY`. These commands change GlyphWorks’ key filter, not Android’s permissions or the other mapper’s bindings. Reclaiming does not turn on a disabled accessibility service or override the **Capture Essential Key** switch.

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

**Access:** Commands are off by default. When you allow them, any installed app that knows the component can issue these commands. The receiver doesn’t accept toy files, code or arbitrary key events, and doesn’t return your data. Turn off **Allow automation commands** to revoke access. That does not undo your decision to stay off the accessibility service. To switch back, choose **Use the GlyphWorks accessibility service** in Automation and enable it yourself in Android settings.
