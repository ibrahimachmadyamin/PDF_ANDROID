package com.pdfku.app.ui.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.pdfku.app.model.EditTool
import com.pdfku.app.model.MarkupType
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.NormRect
import com.pdfku.app.model.PdfAnnotation
import com.pdfku.app.model.ReadingMode
import com.pdfku.app.model.SavedSignature
import com.pdfku.app.model.SearchMatch
import com.pdfku.app.model.TextBox
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val DarkInvertColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

private val SepiaColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

private const val TILE_PX = 768
private const val TILE_MARGIN_PX = 256f
private const val TILE_MIN_ZOOM = 1.35f
private val ZOOM_LEVELS = intArrayOf(2, 3, 4, 6)

private data class TileKey(val level: Int, val tx: Int, val ty: Int)

private data class TileWindow(val level: Int, val tx0: Int, val tx1: Int, val ty0: Int, val ty1: Int)

@Composable
fun PdfPageCanvas(
    pageIndex: Int,
    docVersion: Long,
    aspectRatio: Float,
    zoomScale: Float,
    containerWindowBounds: Rect,
    readingMode: ReadingMode,
    searchMatches: List<SearchMatch>,
    activeSearchMatch: SearchMatch?,
    annotations: List<PdfAnnotation>,
    isEditMode: Boolean,
    activeTool: EditTool,
    selectedColorArgb: Int,
    strokeWidthNorm: Float,
    selectedSignature: SavedSignature?,
    renderPage: suspend (Int, Int) -> Bitmap?,
    renderPageRegion: suspend (Int, NormRect, Int, Int) -> Bitmap?,
    loadWordBoxes: suspend (Int) -> List<TextBox>,
    onAddAnnotation: (PdfAnnotation) -> Unit,
    onUpdateAnnotation: (PdfAnnotation) -> Unit,
    onEraseNear: (NormPoint) -> Unit,
    onRequestTextAt: (NormPoint) -> Unit,
    onRequestEditText: (PdfAnnotation.TextAnnotation) -> Unit,
    onRequestSignaturePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(pageIndex, docVersion) { mutableStateOf<Bitmap?>(null) }
    val tiles = remember(pageIndex, docVersion) { mutableStateMapOf<TileKey, Bitmap>() }
    var wordBoxes by remember(pageIndex, docVersion) { mutableStateOf<List<TextBox>>(emptyList()) }
    var pageWindowBounds by remember { mutableStateOf(Rect.Zero) }

    // Live drawing / moving states
    var activePenPoints by remember { mutableStateOf<List<NormPoint>>(emptyList()) }
    var dragStartNorm by remember { mutableStateOf<NormPoint?>(null) }
    var dragEndNorm by remember { mutableStateOf<NormPoint?>(null) }
    var movingAnnotation by remember { mutableStateOf<PdfAnnotation?>(null) }
    var moveLastNorm by remember { mutableStateOf<NormPoint?>(null) }

    val latestAnnotations by rememberUpdatedState(annotations)

    val colorFilter = when (readingMode) {
        ReadingMode.NORMAL -> null
        ReadingMode.DARK_INVERT -> DarkInvertColorFilter
        ReadingMode.SEPIA -> SepiaColorFilter
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f / aspectRatio.coerceIn(0.25f, 4f))
            .background(if (readingMode == ReadingMode.DARK_INVERT) Color(0xFF121212) else Color.White)
            .onGloballyPositioned { coords ->
                pageWindowBounds = coords.boundsInWindow()
            }
    ) {
        val zoomedWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        // Width of the page at zoom 1x - stays constant while zooming so the base bitmap is NOT re-rendered per zoom step
        val baseW = zoomedWidthPx / zoomScale.coerceAtLeast(1f)
        val renderWidth = ((baseW * 1.6f / 50f).roundToInt() * 50).coerceIn(900, 2048)
        val safeRatio = aspectRatio.coerceIn(0.25f, 4f)

        LaunchedEffect(pageIndex, docVersion, renderWidth) {
            bitmap = renderPage(pageIndex, renderWidth)
        }

        // Choose a zoom level bucket so tiles are rendered at >= screen density (crisp) without re-rendering on every pinch step
        val tileLevel: Int = if (zoomScale > TILE_MIN_ZOOM) {
            ZOOM_LEVELS.firstOrNull { it >= zoomScale - 0.01f } ?: ZOOM_LEVELS.last()
        } else 0

        val tileWindow: TileWindow? = if (
            tileLevel > 0 &&
            !pageWindowBounds.isEmpty &&
            !containerWindowBounds.isEmpty &&
            pageWindowBounds.overlaps(containerWindowBounds)
        ) {
            val levelW = baseW * tileLevel
            val levelH = levelW * safeRatio
            val pw = pageWindowBounds.width.coerceAtLeast(1f)
            val ph = pageWindowBounds.height.coerceAtLeast(1f)
            val interLeft = maxOf(pageWindowBounds.left, containerWindowBounds.left)
            val interTop = maxOf(pageWindowBounds.top, containerWindowBounds.top)
            val interRight = minOf(pageWindowBounds.right, containerWindowBounds.right)
            val interBottom = minOf(pageWindowBounds.bottom, containerWindowBounds.bottom)
            if (interRight > interLeft && interBottom > interTop) {
                val cols = ceil(levelW / TILE_PX).toInt().coerceAtLeast(1)
                val rows = ceil(levelH / TILE_PX).toInt().coerceAtLeast(1)
                val vx0 = ((interLeft - pageWindowBounds.left) / pw) * levelW - TILE_MARGIN_PX
                val vx1 = ((interRight - pageWindowBounds.left) / pw) * levelW + TILE_MARGIN_PX
                val vy0 = ((interTop - pageWindowBounds.top) / ph) * levelH - TILE_MARGIN_PX
                val vy1 = ((interBottom - pageWindowBounds.top) / ph) * levelH + TILE_MARGIN_PX
                TileWindow(
                    level = tileLevel,
                    tx0 = floor(vx0 / TILE_PX).toInt().coerceIn(0, cols - 1),
                    tx1 = floor((vx1 - 1f) / TILE_PX).toInt().coerceIn(0, cols - 1),
                    ty0 = floor(vy0 / TILE_PX).toInt().coerceIn(0, rows - 1),
                    ty1 = floor((vy1 - 1f) / TILE_PX).toInt().coerceIn(0, rows - 1)
                )
            } else null
        } else null

        val baseWKey = baseW.roundToInt()

        LaunchedEffect(pageIndex, docVersion, tileWindow, baseWKey) {
            val win = tileWindow
            if (win == null) {
                if (tiles.isNotEmpty()) tiles.clear()
                return@LaunchedEffect
            }
            delay(50)
            val levelW = baseWKey.toFloat() * win.level
            val levelH = levelW * safeRatio

            // Drop tiles of the current level that are outside the (margin-extended) window
            tiles.keys.filter { k ->
                k.level == win.level && (k.tx !in win.tx0..win.tx1 || k.ty !in win.ty0..win.ty1)
            }.forEach { tiles.remove(it) }

            val cx = (win.tx0 + win.tx1) / 2f
            val cy = (win.ty0 + win.ty1) / 2f
            val needed = buildList {
                for (ty in win.ty0..win.ty1) for (tx in win.tx0..win.tx1) add(tx to ty)
            }.sortedBy { (tx, ty) -> (tx - cx) * (tx - cx) + (ty - cy) * (ty - cy) }

            for ((tx, ty) in needed) {
                val key = TileKey(win.level, tx, ty)
                if (tiles.containsKey(key)) continue
                val px0 = tx * TILE_PX.toFloat()
                val py0 = ty * TILE_PX.toFloat()
                val px1 = minOf(px0 + TILE_PX, levelW)
                val py1 = minOf(py0 + TILE_PX, levelH)
                val outW = (px1 - px0).roundToInt().coerceAtLeast(1)
                val outH = (py1 - py0).roundToInt().coerceAtLeast(1)
                val crop = NormRect(px0 / levelW, py0 / levelH, px1 / levelW, py1 / levelH)
                val bmp = renderPageRegion(pageIndex, crop, outW, outH)
                if (bmp != null) tiles[key] = bmp
            }

            // Everything for the current level is ready: free lower/other level fallback tiles
            tiles.keys.filter { it.level != win.level }.forEach { tiles.remove(it) }
        }

        LaunchedEffect(pageIndex, docVersion, isEditMode, activeTool) {
            if (isEditMode && (activeTool == EditTool.HIGHLIGHT ||
                    activeTool == EditTool.UNDERLINE ||
                    activeTool == EditTool.STRIKETHROUGH) &&
                wordBoxes.isEmpty()
            ) {
                wordBoxes = loadWordBoxes(pageIndex)
            }
        }

        val currentBmp = bitmap
        if (currentBmp == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Image(
                bitmap = currentBmp.asImageBitmap(),
                contentDescription = "Halaman ${pageIndex + 1}",
                contentScale = ContentScale.FillBounds,
                colorFilter = colorFilter,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize()
            )
        }

        val editPointerModifier = if (isEditMode && activeTool != EditTool.NONE) {
            Modifier
                .pointerInput(pageIndex, activeTool, selectedColorArgb, strokeWidthNorm, selectedSignature) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val normPt = NormPoint((offset.x / w).coerceIn(0f, 1f), (offset.y / h).coerceIn(0f, 1f))
                        when (activeTool) {
                            EditTool.TEXT -> {
                                val hitText = latestAnnotations.lastOrNull { ann ->
                                    ann is PdfAnnotation.TextAnnotation && isPointInTextBox(normPt, ann)
                                } as? PdfAnnotation.TextAnnotation
                                if (hitText != null) {
                                    onRequestEditText(hitText)
                                } else {
                                    onRequestTextAt(normPt)
                                }
                            }
                            EditTool.SIGNATURE -> {
                                val sig = selectedSignature
                                if (sig == null) {
                                    onRequestSignaturePicker()
                                } else {
                                    val boxW = 0.28f
                                    val boxH = 0.11f
                                    val rect = NormRect(
                                        left = (normPt.x - boxW / 2f).coerceIn(0f, 1f - boxW),
                                        top = (normPt.y - boxH / 2f).coerceIn(0f, 1f - boxH),
                                        right = (normPt.x + boxW / 2f).coerceIn(boxW, 1f),
                                        bottom = (normPt.y + boxH / 2f).coerceIn(boxH, 1f)
                                    )
                                    onAddAnnotation(
                                        PdfAnnotation.SignatureAnnotation(
                                            id = UUID.randomUUID().toString(),
                                            pageIndex = pageIndex,
                                            rect = rect,
                                            strokes = sig.strokes,
                                            colorArgb = selectedColorArgb
                                        )
                                    )
                                }
                            }
                            EditTool.ERASER -> onEraseNear(normPt)
                            else -> Unit
                        }
                    }
                }
                .pointerInput(pageIndex, activeTool, selectedColorArgb, strokeWidthNorm, selectedSignature, wordBoxes) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val pt = NormPoint((offset.x / w).coerceIn(0f, 1f), (offset.y / h).coerceIn(0f, 1f))
                            when (activeTool) {
                                EditTool.PEN -> activePenPoints = listOf(pt)
                                EditTool.HIGHLIGHT,
                                EditTool.UNDERLINE,
                                EditTool.STRIKETHROUGH -> {
                                    dragStartNorm = pt
                                    dragEndNorm = pt
                                }
                                EditTool.TEXT -> {
                                    val hitText = latestAnnotations.lastOrNull { ann ->
                                        ann is PdfAnnotation.TextAnnotation && isPointInTextBox(pt, ann)
                                    }
                                    if (hitText != null) {
                                        movingAnnotation = hitText
                                        moveLastNorm = pt
                                    }
                                }
                                EditTool.SIGNATURE -> {
                                    val hitSig = latestAnnotations.lastOrNull { ann ->
                                        ann is PdfAnnotation.SignatureAnnotation && ann.rect.contains(pt.x, pt.y, 0.02f)
                                    }
                                    if (hitSig != null) {
                                        movingAnnotation = hitSig
                                        moveLastNorm = pt
                                    } else {
                                        dragStartNorm = pt
                                        dragEndNorm = pt
                                    }
                                }
                                EditTool.ERASER -> onEraseNear(pt)
                                else -> Unit
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val pt = NormPoint(
                                (change.position.x / w).coerceIn(0f, 1f),
                                (change.position.y / h).coerceIn(0f, 1f)
                            )
                            val activeMoving = movingAnnotation
                            val prevPt = moveLastNorm
                            if (activeMoving != null && prevPt != null) {
                                val dx = pt.x - prevPt.x
                                val dy = pt.y - prevPt.y
                                moveLastNorm = pt
                                movingAnnotation = when (activeMoving) {
                                    is PdfAnnotation.TextAnnotation -> activeMoving.copy(
                                        x = (activeMoving.x + dx).coerceIn(0f, 0.95f),
                                        y = (activeMoving.y + dy).coerceIn(0.02f, 0.98f)
                                    )
                                    is PdfAnnotation.SignatureAnnotation -> {
                                        val rw = activeMoving.rect.width
                                        val rh = activeMoving.rect.height
                                        val nl = (activeMoving.rect.left + dx).coerceIn(0f, (1f - rw).coerceAtLeast(0f))
                                        val nt = (activeMoving.rect.top + dy).coerceIn(0f, (1f - rh).coerceAtLeast(0f))
                                        activeMoving.copy(rect = NormRect(nl, nt, nl + rw, nt + rh))
                                    }
                                    else -> activeMoving
                                }
                            } else {
                                when (activeTool) {
                                    EditTool.PEN -> activePenPoints = activePenPoints + pt
                                    EditTool.HIGHLIGHT,
                                    EditTool.UNDERLINE,
                                    EditTool.STRIKETHROUGH,
                                    EditTool.SIGNATURE -> dragEndNorm = pt
                                    EditTool.ERASER -> onEraseNear(pt)
                                    else -> Unit
                                }
                            }
                        },
                        onDragEnd = {
                            val activeMoving = movingAnnotation
                            if (activeMoving != null) {
                                onUpdateAnnotation(activeMoving)
                                movingAnnotation = null
                                moveLastNorm = null
                                return@detectDragGestures
                            }

                            when (activeTool) {
                                EditTool.PEN -> {
                                    if (activePenPoints.size >= 2) {
                                        onAddAnnotation(
                                            PdfAnnotation.StrokeAnnotation(
                                                id = UUID.randomUUID().toString(),
                                                pageIndex = pageIndex,
                                                points = activePenPoints,
                                                colorArgb = selectedColorArgb,
                                                strokeWidthNorm = strokeWidthNorm
                                            )
                                        )
                                    }
                                    activePenPoints = emptyList()
                                }
                                EditTool.HIGHLIGHT, EditTool.UNDERLINE, EditTool.STRIKETHROUGH -> {
                                    val start = dragStartNorm
                                    val end = dragEndNorm
                                    if (start != null && end != null) {
                                        val dragRect = NormRect(start.x, start.y, end.x, end.y).normalized()
                                        if (dragRect.width > 0.01f || dragRect.height > 0.01f) {
                                            val snapped = snapMarkupToWords(dragRect, wordBoxes)
                                            val type = when (activeTool) {
                                                EditTool.HIGHLIGHT -> MarkupType.HIGHLIGHT
                                                EditTool.UNDERLINE -> MarkupType.UNDERLINE
                                                else -> MarkupType.STRIKETHROUGH
                                            }
                                            onAddAnnotation(
                                                PdfAnnotation.MarkupAnnotation(
                                                    id = UUID.randomUUID().toString(),
                                                    pageIndex = pageIndex,
                                                    markupType = type,
                                                    rects = snapped,
                                                    colorArgb = selectedColorArgb
                                                )
                                            )
                                        }
                                    }
                                    dragStartNorm = null
                                    dragEndNorm = null
                                }
                                EditTool.SIGNATURE -> {
                                    val start = dragStartNorm
                                    val end = dragEndNorm
                                    val sig = selectedSignature
                                    if (start != null && end != null) {
                                        if (sig == null) {
                                            onRequestSignaturePicker()
                                        } else {
                                            val rect = NormRect(start.x, start.y, end.x, end.y).normalized()
                                            if (rect.width > 0.03f && rect.height > 0.02f) {
                                                onAddAnnotation(
                                                    PdfAnnotation.SignatureAnnotation(
                                                        id = UUID.randomUUID().toString(),
                                                        pageIndex = pageIndex,
                                                        rect = rect,
                                                        strokes = sig.strokes,
                                                        colorArgb = selectedColorArgb
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    dragStartNorm = null
                                    dragEndNorm = null
                                }
                                else -> {
                                    dragStartNorm = null
                                    dragEndNorm = null
                                }
                            }
                        },
                        onDragCancel = {
                            activePenPoints = emptyList()
                            dragStartNorm = null
                            dragEndNorm = null
                            movingAnnotation = null
                            moveLastNorm = null
                        }
                    )
                }
        } else {
            Modifier
        }

        // Overlay Canvas for HD Region Tile, Search Matches, Annotations, and Live Gesture Preview
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(editPointerModifier)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // 0. High-DPI vector tiles (lower levels first, finest on top)
                if (tiles.isNotEmpty()) {
                    val unit = baseW.coerceAtLeast(1f)
                    for (key in tiles.keys.sortedBy { it.level }) {
                        val bmp = tiles[key] ?: continue
                        if (bmp.isRecycled) continue
                        val levelW = unit * key.level
                        val levelH = levelW * safeRatio
                        val l = key.tx * TILE_PX.toFloat() / levelW
                        val t = key.ty * TILE_PX.toFloat() / levelH
                        val r = minOf((key.tx + 1) * TILE_PX.toFloat(), levelW) / levelW
                        val b = minOf((key.ty + 1) * TILE_PX.toFloat(), levelH) / levelH
                        val dl = floor(l * size.width).toInt()
                        val dt = floor(t * size.height).toInt()
                        val dr = ceil(r * size.width).toInt()
                        val db = ceil(b * size.height).toInt()
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstOffset = IntOffset(dl, dt),
                            dstSize = IntSize((dr - dl).coerceAtLeast(1), (db - dt).coerceAtLeast(1)),
                            colorFilter = colorFilter,
                            filterQuality = FilterQuality.High
                        )
                    }
                }

                // 1. Search highlights
                for (match in searchMatches) {
                    val isActive = match == activeSearchMatch
                    val fill = if (isActive) Color(0x99FF9800) else Color(0x66FFEB3B)
                    for (r in match.rects) {
                        drawRect(
                            color = fill,
                            topLeft = Offset(r.left * size.width, r.top * size.height),
                            size = Size(r.width * size.width, r.height * size.height)
                        )
                    }
                }

                // 2. Saved/session annotations (with live preview for dragged item)
                val activeMove = movingAnnotation
                for (ann in annotations) {
                    val effective = if (activeMove != null && ann.id == activeMove.id) activeMove else ann
                    drawAnnotation(effective)
                }

                // 3. Live pen stroke
                if (activePenPoints.size >= 2) {
                    drawStrokePath(
                        points = activePenPoints,
                        color = Color(selectedColorArgb),
                        strokeWidthPx = (strokeWidthNorm * size.width).coerceAtLeast(2f)
                    )
                }

                // 4. Live drag rect preview
                val ds = dragStartNorm
                val de = dragEndNorm
                if (ds != null && de != null) {
                    val r = NormRect(ds.x, ds.y, de.x, de.y).normalized()
                    drawRect(
                        color = Color(selectedColorArgb).copy(alpha = 0.28f),
                        topLeft = Offset(r.left * size.width, r.top * size.height),
                        size = Size(r.width * size.width, r.height * size.height)
                    )
                    drawRect(
                        color = Color(selectedColorArgb),
                        topLeft = Offset(r.left * size.width, r.top * size.height),
                        size = Size(r.width * size.width, r.height * size.height),
                        style = Stroke(width = 2f)
                    )
                }
            }
        }
    }
}

private fun isPointInTextBox(pt: NormPoint, ann: PdfAnnotation.TextAnnotation): Boolean {
    val lines = ann.text.lines()
    val maxChars = (lines.maxOfOrNull { it.length } ?: 4).coerceIn(4, 30)
    val approxW = (maxChars * 0.015f).coerceIn(0.12f, 0.65f)
    val approxH = (lines.size.coerceAtLeast(1) * 0.035f).coerceIn(0.04f, 0.35f)
    val box = NormRect(
        left = (ann.x - 0.02f).coerceIn(0f, 1f),
        top = (ann.y - 0.035f).coerceIn(0f, 1f),
        right = (ann.x + approxW).coerceIn(0f, 1f),
        bottom = (ann.y + approxH).coerceIn(0f, 1f)
    )
    return box.contains(pt.x, pt.y, 0.02f)
}

private fun snapMarkupToWords(dragRect: NormRect, words: List<TextBox>): List<NormRect> {
    if (words.isEmpty()) return listOf(dragRect)
    val hit = words.filter { it.rect.intersects(dragRect) }.map { it.rect }
    if (hit.isEmpty()) return listOf(dragRect)

    val sorted = hit.sortedWith(compareBy({ (it.top * 40).toInt() }, { it.left }))
    val merged = mutableListOf<NormRect>()
    var cur = sorted.first()
    for (i in 1 until sorted.size) {
        val next = sorted[i]
        val sameLine = kotlin.math.abs(cur.top - next.top) < 0.025f &&
            kotlin.math.abs(cur.bottom - next.bottom) < 0.025f
        if (sameLine) {
            cur = NormRect(
                left = minOf(cur.left, next.left),
                top = minOf(cur.top, next.top),
                right = maxOf(cur.right, next.right),
                bottom = maxOf(cur.bottom, next.bottom)
            )
        } else {
            merged.add(cur)
            cur = next
        }
    }
    merged.add(cur)
    return merged
}

private fun DrawScope.drawAnnotation(ann: PdfAnnotation) {
    when (ann) {
        is PdfAnnotation.MarkupAnnotation -> {
            val baseColor = Color(ann.colorArgb)
            when (ann.markupType) {
                MarkupType.HIGHLIGHT -> {
                    for (r in ann.rects) {
                        drawRect(
                            color = baseColor.copy(alpha = 0.35f),
                            topLeft = Offset(r.left * size.width, r.top * size.height),
                            size = Size(r.width * size.width, r.height * size.height)
                        )
                    }
                }
                MarkupType.UNDERLINE -> {
                    val stroke = maxOf(3f, size.height * 0.003f)
                    for (r in ann.rects) {
                        val y = (r.bottom - r.height * 0.08f) * size.height
                        drawLine(
                            color = baseColor,
                            start = Offset(r.left * size.width, y),
                            end = Offset(r.right * size.width, y),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }
                }
                MarkupType.STRIKETHROUGH -> {
                    val stroke = maxOf(3f, size.height * 0.003f)
                    for (r in ann.rects) {
                        val y = ((r.top + r.bottom) / 2f) * size.height
                        drawLine(
                            color = baseColor,
                            start = Offset(r.left * size.width, y),
                            end = Offset(r.right * size.width, y),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
        is PdfAnnotation.StrokeAnnotation -> {
            drawStrokePath(
                points = ann.points,
                color = Color(ann.colorArgb),
                strokeWidthPx = (ann.strokeWidthNorm * size.width).coerceAtLeast(2f)
            )
        }
        is PdfAnnotation.SignatureAnnotation -> {
            val rect = ann.rect.normalized()
            val strokePx = (0.0045f * size.width).coerceAtLeast(2.5f)
            for (stroke in ann.strokes) {
                if (stroke.size < 2) continue
                val mapped = stroke.map { pt ->
                    NormPoint(
                        x = rect.left + pt.x * rect.width,
                        y = rect.top + pt.y * rect.height
                    )
                }
                drawStrokePath(mapped, Color(ann.colorArgb), strokePx)
            }
        }
        is PdfAnnotation.TextAnnotation -> {
            val paint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = ann.colorArgb
                textSize = (ann.fontSizeSp * (size.height / 800f)).coerceIn(14f, 220f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val lines = ann.text.lines()
            val lineHeight = paint.fontSpacing
            val startX = ann.x * size.width
            val startY = ann.y * size.height
            val canvas = drawContext.canvas.nativeCanvas
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, startX, startY + idx * lineHeight, paint)
            }
        }
    }
}

private fun DrawScope.drawStrokePath(
    points: List<NormPoint>,
    color: Color,
    strokeWidthPx: Float
) {
    if (points.size < 2) return
    val path = Path().apply {
        moveTo(points.first().x * size.width, points.first().y * size.height)
        for (i in 1 until points.size) {
            lineTo(points[i].x * size.width, points[i].y * size.height)
        }
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(
            width = strokeWidthPx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
}
