package com.pdfku.app.model

enum class EditTool {
    NONE,
    HIGHLIGHT,
    UNDERLINE,
    STRIKETHROUGH,
    PEN,
    TEXT,
    SIGNATURE,
    ERASER
}

enum class MarkupType {
    HIGHLIGHT,
    UNDERLINE,
    STRIKETHROUGH
}

data class NormPoint(
    val x: Float,
    val y: Float
)

data class NormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun normalized(): NormRect = NormRect(
        left = minOf(left, right).coerceIn(0f, 1f),
        top = minOf(top, bottom).coerceIn(0f, 1f),
        right = maxOf(left, right).coerceIn(0f, 1f),
        bottom = maxOf(top, bottom).coerceIn(0f, 1f)
    )

    fun contains(px: Float, py: Float, padding: Float = 0.015f): Boolean {
        return px >= left - padding && px <= right + padding &&
            py >= top - padding && py <= bottom + padding
    }

    fun intersects(other: NormRect): Boolean {
        return left <= other.right && right >= other.left &&
            top <= other.bottom && bottom >= other.top
    }
}

sealed class PdfAnnotation(
    open val id: String,
    open val pageIndex: Int
) {
    data class MarkupAnnotation(
        override val id: String,
        override val pageIndex: Int,
        val markupType: MarkupType,
        val rects: List<NormRect>,
        val colorArgb: Int
    ) : PdfAnnotation(id, pageIndex)

    data class StrokeAnnotation(
        override val id: String,
        override val pageIndex: Int,
        val points: List<NormPoint>,
        val colorArgb: Int,
        val strokeWidthNorm: Float
    ) : PdfAnnotation(id, pageIndex)

    data class TextAnnotation(
        override val id: String,
        override val pageIndex: Int,
        val x: Float,
        val y: Float,
        val text: String,
        val colorArgb: Int,
        val fontSizeSp: Float
    ) : PdfAnnotation(id, pageIndex)

    data class SignatureAnnotation(
        override val id: String,
        override val pageIndex: Int,
        val rect: NormRect,
        val strokes: List<List<NormPoint>>,
        val colorArgb: Int
    ) : PdfAnnotation(id, pageIndex)
}

data class SavedSignature(
    val id: String,
    val name: String,
    val strokes: List<List<NormPoint>>
)

