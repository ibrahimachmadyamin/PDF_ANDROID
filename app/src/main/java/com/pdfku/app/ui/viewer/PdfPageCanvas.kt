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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import com.pdfku.app.model.EditTool
import com.pdfku.app.model.MarkupType
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.NormRect
import com.pdfku.app.model.PdfAnnotation
import com.pdfku.app.model.ReadingMode
import com.pdfku.app.model.SavedSignature
import com.pdfku.app.model.SearchMatch
import com.pdfku.app.model.TextBox
import java.util.UUID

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

@Composable
fun PdfPageCanvas(
    pageIndex: Int,
    docVersion: Long,
    aspectRatio: Float,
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
    loadWordBoxes: suspend (Int) -> List<TextBox>,
    onAddAnnotation: (PdfAnnotation) -> Unit,
    onEraseNear: (NormPoint) -> Unit,
    onRequestTextAt: (NormPoint) -> Unit,
    onRequestSignaturePicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(pageIndex, docVersion) { mutableStateOf<Bitmap?>(null) }
    var wordBoxes by remember(pageIndex, docVersion) { mutableStateOf<List<TextBox>>(emptyList()) }

    // Live drawing states
    var activePenPoints by remember { mutableStateOf<List<NormPoint>>(emptyList()) }
    var dragStartNorm by remember { mutableStateOf<NormPoint?>(null) }
    var dragEndNorm by remember { mutableStateOf<NormPoint?>(null) }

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
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx().toInt() }
        val renderWidth = (widthPx * 2).coerceIn(720, 2048)

        LaunchedEffect(pageIndex, docVersion, renderWidth) {
            bitmap = renderPage(pageIndex, renderWidth)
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
                            EditTool.TEXT -> onRequestTextAt(normPt)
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
                    if (activeTool == EditTool.TEXT) return@pointerInput
                    detectDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val pt = NormPoint((offset.x / w).coerceIn(0f, 1f), (offset.y / h).coerceIn(0f, 1f))
                            when (activeTool) {
                                EditTool.PEN -> activePenPoints = listOf(pt)
                                EditTool.HIGHLIGHT,
                                EditTool.UNDERLINE,
                                EditTool.STRIKETHROUGH,
                                EditTool.SIGNATURE -> {
                                    dragStartNorm = pt
                                    dragEndNorm = pt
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
                            when (activeTool) {
                                EditTool.PEN -> activePenPoints = activePenPoints + pt
                                EditTool.HIGHLIGHT,
                                EditTool.UNDERLINE,
                                EditTool.STRIKETHROUGH,
                                EditTool.SIGNATURE -> dragEndNorm = pt
                                EditTool.ERASER -> onEraseNear(pt)
                                else -> Unit
                            }
                        },
                        onDragEnd = {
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
                        }
                    )
                }
        } else {
            Modifier
        }

        // Overlay Canvas for Search Matches, Annotations, and Active Gesture Preview
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(editPointerModifier)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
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

                // 2. Saved/session annotations
                for (ann in annotations) {
                    drawAnnotation(ann)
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

            // Text annotations rendered cleanly with Compose Text/Canvas fallback
            // Actually drawing text via nativeCanvas inside Canvas keeps scale exact when zooming!
            // Let's draw text annotations directly via Android Paint on drawContext.canvas.nativeCanvas below.
        }
    }
}

private fun snapMarkupToWords(dragRect: NormRect, words: List<TextBox>): List<NormRect> {
    if (words.isEmpty()) return listOf(dragRect)
    val hit = words.filter { it.rect.intersects(dragRect) }.map { it.rect }
    if (hit.isEmpty()) return listOf(dragRect)

    // Merge words on the same horizontal line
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
                textSize = (ann.fontSizeSp * (size.height / 800f)).coerceIn(14f, 96f)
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
