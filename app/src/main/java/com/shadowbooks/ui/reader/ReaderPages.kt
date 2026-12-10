package com.shadowbooks.ui.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.shadowbooks.R
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

// White paper -> navy, black ink -> ivory. The file and cached bitmaps remain untouched.
private val nightMatrix = floatArrayOf(
    -0.92f, 0f, 0f, 0f, 245f,
    0f, -0.85f, 0f, 0f, 239f,
    0f, 0f, -0.75f, 0f, 233f,
    0f, 0f, 0f, 1f, 0f,
)
private val nightFilter = ColorFilter.colorMatrix(ColorMatrix(nightMatrix))

/** What the automatic reader wants drawn above the pages, if anything. */
internal data class NarrationOverlay(
    val pageIndex: Int,
    val lineBox: List<Float>,
    /** 0..1 along the line (right to left for Arabic). */
    val progress: Float,
    val showFinger: Boolean,
)

@Composable
internal fun ReaderPages(
    document: ReaderDocument,
    view: ReaderViewport,
    title: String,
    night: Boolean,
    focus: Boolean,
    arabicPages: IntArray,
    onReveal: () -> Unit,
    narration: NarrationOverlay? = null,
    modifier: Modifier = Modifier,
) {
    val reveal = if (focus) Modifier.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClickLabel = stringResource(R.string.reader_reveal),
        onClick = onReveal,
    ) else Modifier
    Box(modifier.fillMaxSize().onSizeChanged(view::resize).then(reveal).pointerInput(view) {
        // Intercept only multi-touch. One finger belongs to the native lazy list (drag/fling)
        // or to horizontal pan on an enlarged page; a pinch must not accidentally turn a page.
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var pinching = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    pinching = true
                    val center = event.calculateCentroid(useCurrent = false)
                    if (center != Offset.Unspecified) view.transform(center, event.calculatePan(), event.calculateZoom())
                }
                if (pinching) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }) {
        if (view.size.width > 0 && view.size.height > 0) {
            LazyColumn(state = view.list, modifier = Modifier.fillMaxSize()) {
                items(count = document.pageCount, key = { it }) { index ->
                    PdfPage(document, view, title, index, night, if (index in arabicPages) document.arabicText(index) else null)
                }
            }
            if (narration != null) {
                NarrationFinger(narration, view, night)
            }
            if (!focus && view.count > 1 && view.list.isScrollInProgress) {
                val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                Canvas(Modifier.align(Alignment.CenterStart).fillMaxHeight().padding(vertical = 50.dp).width(3.dp)) {
                    val first = view.list.layoutInfo.visibleItemsInfo.firstOrNull() ?: return@Canvas
                    val fraction = (first.index - first.offset.toFloat() / first.size.coerceAtLeast(1)) / (view.count - 1)
                    val thumb = minOf(size.height, 24.dp.toPx())
                    drawRoundRect(tint, Offset(0f, (size.height - thumb) * fraction.coerceIn(0f, 1f)),
                        Size(size.width, thumb), CornerRadius(size.width / 2f))
                }
            }
        }
    }
}

@Composable
private fun PdfPage(document: ReaderDocument, view: ReaderViewport, title: String, index: Int, night: Boolean, arabicText: String?) {
    var page by remember(document, index, arabicText) { mutableStateOf<RenderedPage?>(null) }
    var failed by remember(document, index, arabicText) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // A second resolution tier improves enlarged text without rasterizing every pinch frame.
    val target = (view.size.width * if (view.zoom >= 1.5f) 2f else 1.15f).roundToInt().coerceIn(640, 2304)
    val bucket = ((target + 127) / 128) * 128
    LaunchedEffect(document, index, bucket, arabicText, retry) {
        failed = false
        try {
            val rendered = document.page(index, bucket, arabicText != null)
            view.noteAspect(index, rendered.aspect)
            page = rendered
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    val layout = view.layout(index)
    val description = stringResource(R.string.reader_page_description, title, (index + 1).arabicDigits(), view.count.arabicDigits())
    Box(
        modifier = Modifier.fillMaxWidth().height(with(LocalDensity.current) { layout.slotHeight.toDp() })
            .clipToBounds().draggable(
                state = rememberDraggableState { dx -> view.dragHorizontally(index, dx) },
                orientation = Orientation.Horizontal,
                enabled = layout.width > view.size.width + 1,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val image = remember(page) { page?.bitmap?.asImageBitmap() }
        when {
            image != null -> Canvas(Modifier.fillMaxSize().semantics {
                contentDescription = if (arabicText == null) description else "$description\n$arabicText"
            }) {
                val at = IntOffset(layout.left(view.size.width, view.panFraction).roundToInt(), layout.top.roundToInt())
                val extent = IntSize(layout.width.roundToInt().coerceAtLeast(1), layout.height.roundToInt().coerceAtLeast(1))
                drawImage(
                    image = image,
                    dstOffset = at, dstSize = extent,
                    colorFilter = if (night) nightFilter else null,
                    filterQuality = FilterQuality.Medium,
                )
            }
            failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.reader_page_error))
                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.reader_retry)) }
            }
            else -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
        }
    }
}

/**
 * «الإصبع» — a soft band over the line being read, with a translucent white hand
 * that glides along it. Coordinates come from the narration sidecar (normalised
 * 0..1 of the PDF page) and are mapped through the live page layout on every
 * frame, so zoom and pan keep it exactly on the text. Arabic is read right to
 * left, so the band fills from the right margin and the hand starts there.
 */
@Composable
private fun BoxScope.NarrationFinger(overlay: NarrationOverlay, view: ReaderViewport, night: Boolean) {
    if (overlay.lineBox.size < 4) return
    val item = view.list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == overlay.pageIndex }
        ?: return
    val layout = view.layout(overlay.pageIndex)
    if (layout.width <= 0f || layout.height <= 0f) return
    val pageLeft = layout.left(view.size.width, view.panFraction)
    val pageTop = item.offset + layout.top
    val band = if (night) Color(0xFFF3D27A) else Color(0xFFFFE27A)

    Canvas(Modifier.fillMaxSize()) {
        val left = pageLeft + overlay.lineBox[0] * layout.width
        val top = pageTop + overlay.lineBox[1] * layout.height
        val right = pageLeft + overlay.lineBox[2] * layout.width
        val bottom = pageTop + overlay.lineBox[3] * layout.height
        // No band while the page bitmap is still being rasterised.
        if (right <= left || bottom <= top) return@Canvas
        if (left > size.width || right < 0f || top > size.height || bottom < 0f) return@Canvas
        // Arabic reads right to left: the head starts at the right margin and
        // travels left, and the band fills behind it from the right.
        val span = readingHead(left, right, overlay.progress)
        val headX = span.head
        val travel = span.travelled
        // The whole line sits in a faint wash; the part already read is filled
        // from the head back to the right margin, so the emphasis follows the
        // voice instead of covering the line before it is spoken.
        val pad = 2.dp.toPx()
        drawRoundRect(
            color = band.copy(alpha = 0.14f),
            topLeft = Offset(left - pad, top - pad),
            size = Size(right - left + pad * 2, bottom - top + pad * 2),
            cornerRadius = CornerRadius(4.dp.toPx()),
        )
        if (travel > pad) {
            drawRoundRect(
                color = band.copy(alpha = 0.34f),
                topLeft = Offset(headX, top - pad),
                size = Size(right - headX + pad, bottom - top + pad * 2),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
        }
        drawCircle(
            color = band.copy(alpha = 0.55f),
            radius = ((bottom - top) * 0.62f).coerceIn(6.dp.toPx(), 22.dp.toPx()),
            center = Offset(headX, (top + bottom) / 2f),
        )
    }
    if (overlay.showFinger) {
        // The hand sits just under the line and slides with the reading head,
        // right to left, on the same coordinates as the band above. The emoji is
        // drawn in white so it does not bring its own colour onto the page; it
        // stays translucent so the word underneath is still readable.
        // Same arithmetic as the band, in screen pixels, so the hand can never
        // drift from the fill it leads.
        val fingerSpan = readingHead(
            pageLeft + layout.width * overlay.lineBox[0],
            pageLeft + layout.width * overlay.lineBox[2],
            overlay.progress,
        )
        val headX = fingerSpan.head.coerceIn(0f, view.size.width.toFloat())
        val headY = (pageTop + layout.height * overlay.lineBox[3]).coerceIn(0f, view.size.height.toFloat())
        val fingerSize = 26.sp
        val sizePx = with(LocalDensity.current) { fingerSize.toPx() }
        Text(
            text = "👆",
            color = Color.White,
            fontSize = fingerSize,
            modifier = Modifier
                .offset {
                    // Mirror the hand so the index finger points the way the line
                    // is read (leftwards) instead of back to the right margin.
                    IntOffset(
                        (headX - sizePx / 2f).roundToInt(),
                        (headY - sizePx / 6f).roundToInt(),
                    )
                }
                .graphicsLayer {
                    // Translucent, not transparent: the word under the hand stays
                    // legible, while the white still carries.
                    alpha = 0.80f
                    scaleX = -1f
                }
                // The emoji platform often substitutes a colour bitmap that ignores
                // the text colour, so the drawn glyph is tinted white inside an
                // isolated layer: every coloured pixel becomes white, and SrcIn
                // keeps the emoji's own shape and anti-aliased edges.
                .drawWithContent {
                    drawContext.canvas.saveLayer(
                        Rect(0f, 0f, size.width, size.height),
                        Paint().apply {
                            colorFilter = ColorFilter.tint(Color.White, BlendMode.SrcIn)
                        },
                    )
                    drawContent()
                    drawContext.canvas.restore()
                },
        )
    }
}
