package space.linuxct.glyphworks.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clipScrollableContainer
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import space.linuxct.glyphworks.R
import space.linuxct.glyphworks.core.PrefKeys
import space.linuxct.glyphworks.ui.design.MATRIX_DISC_COLOR
import space.linuxct.glyphworks.ui.design.drawMatrix
import space.linuxct.glyphworks.ui.theme.LUCENT_SURFACE_ALPHA
import space.linuxct.glyphworks.ui.theme.lucent
import kotlin.math.abs
import kotlin.math.roundToInt

/** Browsing follows the toy ID even when a saved order changes its position. */
@Stable
internal class ToyDeckState(order: List<String>, initialId: String) {
    private val model = ToyDeckOrder(order, initialId)
    var order by mutableStateOf(model.order)
        private set
    var selectedId by mutableStateOf(model.selectedId)
        private set
    var position by mutableFloatStateOf(model.selectedIndex.toFloat())
        private set
    private var settle: Job? = null
    private var swipeStartPosition = position
    val cards by derivedStateOf { this.order + ToyRequest.ID }
    val selectedIndex: Int get() = cards.indexOf(selectedId)

    fun beginSwipe() {
        settle?.cancel()
        swipeStartPosition = position
        model.select(position.roundToInt())
        selectedId = model.selectedId
    }

    fun swipe(pages: Float) {
        position = (position + pages).coerceIn(0f, cards.lastIndex.toFloat())
        model.select(position.roundToInt())
        selectedId = model.selectedId
    }

    fun focus(index: Int, scope: CoroutineScope) {
        settle?.cancel()
        val target = index.coerceIn(cards.indices)
        model.select(target)
        selectedId = model.selectedId
        settle = scope.launch {
            animate(position, target.toFloat(), animationSpec = spring(
                dampingRatio = 1f, stiffness = 650f, visibilityThreshold = 0.002f,
            )) { value, _ -> position = value.coerceIn(0f, cards.lastIndex.toFloat()) }
        }
    }

    fun finishSwipe(velocity: Float, scope: CoroutineScope) {
        focus(toyDeckSnapTarget(position, velocity, cards.size, swipeStartPosition), scope)
    }

    fun stop() {
        settle?.cancel()
        position = selectedIndex.toFloat()
    }

    fun applyOrder(order: List<String>): Boolean {
        if (!model.applyOrder(order)) return false
        settle?.cancel()
        this.order = model.order
        position = model.selectedIndex.toFloat()
        return true
    }
}

private val ToyDeckTrackHeight = 218.dp
private val ToyDeckCardHeight = 184.dp
// Leave room beneath the rotated outer cards for their blur and shadows.
private val LucentDeckBottomGutter = 38.dp
internal val LucentToyDeckHeight = ToyDeckTrackHeight + LucentDeckBottomGutter
internal val LucentToyDeckTopInset = (ToyDeckTrackHeight - ToyDeckCardHeight) / 2f
private val ToyDeckDiscSize = 92.dp

@Composable
internal fun ToyDeck(
    state: ToyDeckState,
    panelSize: Int,
    thumbnails: Map<String, IntArray>,
    onToggle: (String, Boolean) -> Unit,
    onEditOrder: () -> Unit,
    onGesture: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val velocity = remember { ToyDeckVelocity() }
    var swiping by remember { mutableStateOf(false) }
    var orderMenuId by remember { mutableStateOf<String?>(null) }
    var orderMenuPoint by remember { mutableStateOf<Offset?>(null) }
    var deckCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }
    val editOrder = stringResource(R.string.toys_edit_order)
    fun closeOrderMenu() {
        orderMenuId = null
        state.focus(state.selectedIndex, scope)
    }
    val reportGesture by rememberUpdatedState(onGesture)
    val lucent = MaterialTheme.lucent
    val colors = MaterialTheme.colorScheme
    val pageColor = colors.background.copy(alpha = 1f)
    val faceColor = if (lucent) {
        val neutral = if (pageColor.luminance() < 0.5f) Color(0xFF242424) else Color(0xFFF5F5F5)
        lerp(neutral, colors.surfaceContainerHigh, 0.30f)
    } else {
        colors.surfaceContainerHigh
    }
    val cardRadius = 28.dp
    val cardShape = RoundedCornerShape(cardRadius)
    val classicSideBlur = if (lucent) null else remember(density) {
        val radius = with(density) { 0.5.dp.toPx() }
        BlurEffect(radius, radius, TileMode.Decal)
    }
    val edgeBlur = if (lucent) remember(density) {
        // Reuse the filters while the card moves between the front and the edge.
        Array(18) { index ->
            val radius = ((index + 1) * 0.5f).dp
            val px = with(density) { radius.toPx() }
            BlurEffect(px, px, TileMode.Decal) to LayerOutsets(radius * 3f + 5.dp)
        }
    } else null
    val deckBounds = modifier.fillMaxWidth().height(if (lucent) LucentToyDeckHeight else ToyDeckTrackHeight)
    // Crop the fan horizontally, but let its lowest cards and shadows finish drawing below it.
    val deckClip = if (lucent) deckBounds.clipScrollableContainer(Orientation.Horizontal) else deckBounds.clipToBounds()
    BoxWithConstraints(deckClip) {
        val fanWidth = (maxWidth * 0.39f).coerceIn(132.dp, 170.dp)
        // Leave room for the side discs without changing card size as focus moves.
        val lucentWidth = maxOf(maxWidth / 3f, maxWidth / 2f - ToyDeckDiscSize / 2f - 14.dp)
        val cardWidth = if (lucent) minOf(fanWidth, lucentWidth) else fanWidth
        // Overlap the wings without resizing either card at the paint-order handoff.
        val overlap = minOf(34.dp, cardWidth * 0.22f)
        val stride = with(density) { (if (lucent) cardWidth - overlap else cardWidth * 0.66f).toPx() }
        val viewportHalf = with(density) { maxWidth.toPx() / 2f }
        Box(
            Modifier.fillMaxSize().onGloballyPositioned { deckCoordinates = it }.pointerInput(state) {
                // Reserve touches in the deck before either horizontal gesture reaches its
                // slop. The enclosing tab pager must not compete for this same swipe.
                awaitEachGesture {
                    touchPoint = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                    swiping = false
                    state.beginSwipe()
                    reportGesture(true)
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.firstOrNull { it.pressed }?.let { touchPoint = it.position }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        touchPoint = null
                        // A tap in the empty deck gutter must not leave an interrupted
                        // animation halfway between cards. Drags finish in their own handler.
                        if (!swiping && orderMenuId == null) state.finishSwipe(0f, scope)
                        reportGesture(false)
                    }
                }
            }.pointerInput(state, stride, sign, orderMenuId != null) {
                if (orderMenuId != null) return@pointerInput
                detectDragGestures(
                    orientationLock = Orientation.Horizontal,
                    onDragStart = { down, _, _ ->
                        swiping = true
                        velocity.reset(down.uptimeMillis, down.position.x)
                    },
                    onDragEnd = { up ->
                        state.finishSwipe(-velocity.atRelease(up.uptimeMillis) * sign / stride, scope)
                        swiping = false
                    },
                    onDragCancel = {
                        state.finishSwipe(0f, scope)
                        swiping = false
                    },
                ) { change, amount ->
                    change.consume()
                    change.historical.forEach { velocity.add(it.uptimeMillis, it.position.x) }
                    velocity.add(change.uptimeMillis, change.position.x)
                    state.swipe(-amount.x * sign / stride)
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            state.cards.forEachIndexed { index, id -> key(id) {
                // Keep only the visible cards and the next entering pair composed.
                if (abs(index - state.position) <= 3.2f) {
                    val centered = id == state.selectedId
                    val request = id == ToyRequest.ID
                    val enabled = if (request) false else {
                        val checked by rememberPref(PrefKeys.screenEnabled(id)) {
                            it.getBoolean(PrefKeys.screenEnabled(id), true)
                        }
                        checked
                    }
                    val name = if (request) stringResource(R.string.toys_request_title) else ToyRoster.title(id, rememberFeedEntries())
                    val status = if (request) null else stringResource(if (enabled) R.string.toys_enabled else R.string.toys_disabled)
                    val slot = index - state.position
                    val materialDistance = if (lucent) abs(slot) else 0f
                    val rimStrength = (1f - materialDistance).coerceAtLeast(0f)
                    val recede = ((materialDistance - 0.25f) / 1.45f).coerceIn(0f, 1f)
                    val glass = recede * recede * (3f - 2f * recede)
                    val cardFilter = if (edgeBlur != null && viewportHalf > 0f) {
                        val edge = ((materialDistance * stride / viewportHalf - 0.25f) / 0.75f).coerceIn(0f, 1f)
                        // Keep the shoulders readable; reserve the strong defocus for the perimeter.
                        val blur = edge * edge * edge
                        edgeBlur.getOrNull((blur * edgeBlur.size).roundToInt() - 1)
                    } else null
                    Surface(
                        modifier = Modifier
                            .width(cardWidth).height(ToyDeckCardHeight)
                            .zIndex(10f - abs(slot))
                            .graphicsLayer {
                                val distance = abs(slot).coerceAtMost(3f)
                                translationX = slot * stride * sign
                                val drop = when {
                                    lucent -> distance.coerceAtMost(2f) * 12.dp.toPx()
                                    else -> distance * 9.dp.toPx()
                                }
                                // Use the extra height below the track, not around its center.
                                translationY = if (lucent) drop - LucentDeckBottomGutter.toPx() / 2f else drop
                                val scale = if (lucent) 1f else 1f - distance * 0.13f
                                scaleX = scale
                                scaleY = scale
                                rotationZ = when {
                                    lucent -> slot.coerceIn(-1f, 1f) * 3f * sign
                                    else -> slot.coerceIn(-2f, 2f) * 3f * sign
                                }
                                if (!lucent) alpha = (1f - distance * 0.24f).coerceAtLeast(0.12f)
                                renderEffect = cardFilter?.first
                                if (cardFilter != null) outsets = cardFilter.second
                            }
                            // Keep the shadow outside the rounded card.
                            .dropShadow(cardShape, Shadow(
                                radius = 3.dp,
                                color = Color.Black.copy(alpha = when {
                                    lucent -> 0.14f - glass * 0.10f
                                    centered -> 0.10f
                                    else -> 0f
                                }),
                                offset = DpOffset(0.dp, 2.dp),
                            )),
                        shape = cardShape,
                        color = if (lucent) lerp(faceColor, pageColor, 0.32f * glass)
                            .copy(alpha = 1f - (1f - LUCENT_SURFACE_ALPHA) * glass) else faceColor,
                        contentColor = if (lucent) colors.onSurface else contentColorFor(faceColor),
                        border = when {
                            lucent -> BorderStroke(
                                1.25.dp,
                                lerp(colors.outlineVariant.copy(alpha = 0.40f * glass),
                                    colors.primary.copy(alpha = 0.72f), rimStrength),
                            )
                            centered -> BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.72f))
                            else -> BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f))
                        },
                    ) {
                        Box(
                            Modifier.fillMaxSize().semantics {
                                selected = centered
                                if (lucent) contentDescription = name
                                if (status != null) stateDescription = status
                            }.combinedClickable(
                                interactionSource = null,
                                indication = ripple(),
                                role = Role.Button,
                                onClick = { state.focus(index, scope) },
                                onLongClickLabel = if (request) null else editOrder,
                                onLongClick = if (request) null else ({
                                    orderMenuPoint = touchPoint?.let { point ->
                                        deckCoordinates?.takeIf { it.isAttached }?.localToWindow(point)
                                    }
                                    orderMenuId = id
                                }),
                            ),
                        ) {
                            CardContent(
                                name = name,
                                thumbnail = thumbnails[id],
                                panelSize = panelSize,
                                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                lucent = lucent,
                                classicPreviewBlur = if (!centered && abs(index - state.position) >= 0.85f)
                                    classicSideBlur else null,
                            )
                            // Only Classic exposes the toggle, and only the center can change it.
                            if (!lucent && !request && centered) {
                                IconToggleButton(
                                    checked = enabled,
                                    onCheckedChange = { onToggle(id, it) },
                                    modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(48.dp),
                                ) {
                                    ToyEnabledMark(enabled, stringResource(
                                        if (enabled) R.string.toys_disable else R.string.toys_enable, name,
                                    ))
                                }
                            } else if (!lucent && !request) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(2.dp).size(48.dp),
                                    contentAlignment = Alignment.Center,
                                ) { ToyEnabledMark(enabled, null) }
                            }
                            if (orderMenuId == id) {
                                Popup(
                                    popupPositionProvider = remember(orderMenuPoint) { ToyOrderMenuPosition(orderMenuPoint) },
                                    onDismissRequest = ::closeOrderMenu,
                                    properties = PopupProperties(focusable = true),
                                ) {
                                    Surface(
                                        modifier = Modifier.width(IntrinsicSize.Max),
                                        shape = RoundedCornerShape(16.dp),
                                        color = colors.surfaceContainerHigh,
                                        shadowElevation = 8.dp,
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(editOrder) },
                                            onClick = {
                                                closeOrderMenu()
                                                onEditOrder()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } }
        }
    }
}

private class ToyOrderMenuPosition(private val touch: Offset?) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        // Keyboard and accessibility long-clicks have no touch position.
        val x = touch?.x?.roundToInt() ?: anchorBounds.center.x
        val y = touch?.y?.roundToInt() ?: anchorBounds.center.y
        return IntOffset(
            (x - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            (y - popupContentSize.height / 2).coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
        )
    }
}

@Composable
private fun CardContent(
    name: String,
    thumbnail: IntArray?,
    panelSize: Int,
    modifier: Modifier,
    lucent: Boolean,
    classicPreviewBlur: BlurEffect?,
) {
    Column(
        modifier.padding(top = 26.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val discSize = if (lucent) Modifier.widthIn(max = ToyDeckDiscSize).fillMaxWidth().aspectRatio(1f)
            else Modifier.size(ToyDeckDiscSize)
            ToyThumbnail(thumbnail, panelSize, discSize, classicPreviewBlur)
        }
        Text(
            name,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                .then(if (lucent) Modifier.heightIn(min = 24.dp).clearAndSetSemantics {} else Modifier.height(24.dp)),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Normal,
            autoSize = if (lucent) null else TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 14.sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ToyThumbnail(
    thumbnail: IntArray?,
    panelSize: Int,
    modifier: Modifier,
    blur: BlurEffect? = null,
) {
    // Paint the solid backing separately from the LEDs.
    Box(modifier.clip(CircleShape).drawBehind { drawCircle(MATRIX_DISC_COLOR) }) {
        val effect = if (blur == null) Modifier else Modifier.graphicsLayer { renderEffect = blur }
        Canvas(Modifier.matchParentSize().then(effect)) {
            if (thumbnail != null) drawMatrix(center, size.minDimension / 2f, panelSize, thumbnail)
        }
    }
}

@Composable
private fun ToyEnabledMark(enabled: Boolean, description: String?) {
    Box(
        Modifier.size(27.dp).background(
            if (enabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.surfaceContainerHighest,
            CircleShape,
        ), contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.Check, description,
            modifier = Modifier.size(18.dp),
            tint = if (enabled) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
    }
}
