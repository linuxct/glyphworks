# Lucent toy deck: sharp previews and a home for Edit order

**Proposal only · `main` · Lucent Toys tab.** Keep the overlapping fan. Make depth come from one card physically covering another, not from making a Glyph harder to see. Put **Edit order** directly beneath the fan as a collection action.

## 1. Design the part of the card you can see

The LED pattern is the toy’s identifier. Blur smears the gaps between LEDs; fading the whole card instead makes neighboring toys look disabled. Neither solves the other problem in the current fan: a perfectly sharp name is still unreadable if its first half is behind another card.

- **Front card:** keep the existing size, face color, thin focus rim, centered 92 dp matrix and caption. Make the face fully opaque so no ink shows through from behind it.
- **Immediate neighbors:** keep the same pixel art, brightness and type. Move the disc **and its caption together** toward the exposed side of the card: left on the visible left wing, right on the visible right wing. Fit the disc inside this strip with approximately 8 dp of breathing room on each side. Give the caption that same strip, with a normal trailing ellipsis rather than shrinking it to fit. This matters for Ambient and Clock: their thumbnails can look alike, so their names are useful.
- **Outer peeks:** a cropped disc and the edge of a card are enough to say “more this way.” Don’t squeeze a caption into a sliver that cannot show a word. Keep the full toy name accessible on its card even when the visual caption is shortened or omitted. Don’t invent placeholder cards at the ends.
- **Material:** use opaque Lucent faces, with the back faces a little closer to the page tone. Keep the focus rim on the front. No blur, frosted duplicate, edge veil, or whole-card alpha on the Lucent deck. Enabled/disabled state must not drive this treatment; that is what **Active** communicates.

**Implementation cue:** in [ToyDeck.kt](../app/src/main/kotlin/space/linuxct/glyphworks/ui/ToyDeck.kt), keep the existing stride, scale, tilt, z-order and hit targets. At rest the first neighbor is `0.66 × cardWidth` off center and scaled to `0.87`. That leaves roughly 68% of its local width exposed; the middle of that strip is about `0.16 × cardWidth` outward from its own center. Use that as the framing target, not as a hard-coded screen offset. Ease the framing from zero to that target using fractional `visualSlot`, mirrored once for RTL; don’t switch layouts at `selectedId`’s halfway change. A held card keeps its front presentation. Remove `ToyDeckFrost.kt` and its offscreen passes; draw the existing matrix once, with a simple face and rim. Leave `classicSideBlur` and the navigation pill’s real backdrop blur alone.

## 2. Put Edit order below what it reorders

Move the existing text button from the empty right-hand row above the fan to a **centered footer immediately below it**. Above the deck, its proximity to **Toy settings**, **Play on Glyph** and **Active** makes it look like another setting for the selected toy. Below the deck it reads as an action on the whole collection. Keep the words **Edit order**: a bare hamburger here would suggest a menu, while a hamburger *on a dialog row* is a drag handle.

In [ToysTab.kt](../app/src/main/kotlin/space/linuxct/glyphworks/ui/ToysTab.kt), move the action into the `deck` list item, after `ToyDeck`, **outside its gesture surface**. Reuse the current 48 dp button row rather than adding another one: the fan moves up, the footer takes its place below, and the phone preview doesn’t need resizing. Keep the button low-emphasis, in the scrolling content, with the existing bottom inset so it can clear the floating nav even at large text sizes. No new heading, pill, toolbar action or navigation destination.

It stays a shortcut, not an edit mode. Long-press-and-drag on the fan remains available without it. The footer opens the existing handle-only reorder dialog, including when browsing **Request a toy**; the request card itself remains outside the reorderable list.

## Acceptance for implementation

- Run `./gradlew :app:testGithubDebugUnitTest --tests '*ToySelectorRenderTest'`. Use the existing [selector renders](../app/src/test/kotlin/space/linuxct/glyphworks/ui/ToySelectorRenderTest.kt) for both panel sizes, first/middle/last cards, light/dark and the short, large-text viewport. Check that the footer can be scrolled fully above the nav and still opens the dialog.
- On the attached Phone (4a) Pro, use the side-by-side preview build. Inspect a settled middle card and a **slow half-swipe in both directions**. Adjacent LED cells should remain distinct, neighboring names should start in view, and neither preview should jump when the front card changes. Check mirrored placement in RTL. Tap a neighbor and long-press-drag the center; the hit targets should still follow the cards, not their shifted artwork.
- From the new footer, drag a dialog handle, cancel, then repeat and save. Cancel must preserve order; save must preserve the browsed toy. Row taps must not reorder. Leave the preview hero, Play/Active row, nav glass and Classic theme unchanged. Update `docs/TECHNICAL.md`’s old sharpening description only when the design ships. Do not commit as part of this work.
