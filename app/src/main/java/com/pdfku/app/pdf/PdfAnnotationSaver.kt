package com.pdfku.app.pdf

import android.graphics.Color
import com.pdfku.app.model.MarkupType
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.PdfAnnotation
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

object PdfAnnotationSaver {

    suspend fun saveAnnotatedPdf(
        sourceFile: File,
        password: String?,
        annotationsByPage: Map<Int, List<PdfAnnotation>>,
        outputStream: OutputStream
    ) = withContext(Dispatchers.IO) {
        val doc = if (password.isNullOrEmpty()) {
            PDDocument.load(sourceFile)
        } else {
            PDDocument.load(sourceFile, password)
        }

        doc.use { pdDoc ->
            if (pdDoc.isEncrypted) {
                pdDoc.isAllSecurityToBeRemoved = true
            }

            for ((pageIndex, pageAnnotations) in annotationsByPage) {
                if (pageAnnotations.isEmpty()) continue
                if (pageIndex !in 0 until pdDoc.numberOfPages) continue

                val page = pdDoc.getPage(pageIndex)
                val cropBox = page.cropBox
                val rotation = ((page.rotation % 360) + 360) % 360

                PDPageContentStream(
                    pdDoc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    for (ann in pageAnnotations) {
                        when (ann) {
                            is PdfAnnotation.MarkupAnnotation ->
                                drawMarkup(cs, cropBox, rotation, ann)
                            is PdfAnnotation.StrokeAnnotation ->
                                drawStroke(cs, cropBox, rotation, ann)
                            is PdfAnnotation.TextAnnotation ->
                                drawText(cs, cropBox, rotation, ann)
                            is PdfAnnotation.SignatureAnnotation ->
                                drawSignature(cs, cropBox, rotation, ann)
                        }
                    }
                }
            }

            pdDoc.save(outputStream)
        }
    }

    private fun drawMarkup(
        cs: PDPageContentStream,
        cropBox: PDRectangle,
        rotation: Int,
        ann: PdfAnnotation.MarkupAnnotation
    ) {
        val r = Color.red(ann.colorArgb) / 255f
        val g = Color.green(ann.colorArgb) / 255f
        val b = Color.blue(ann.colorArgb) / 255f

        when (ann.markupType) {
            MarkupType.HIGHLIGHT -> {
                cs.saveGraphicsState()
                val gs = PDExtendedGraphicsState().apply {
                    nonStrokingAlphaConstant = 0.35f
                }
                cs.setGraphicsStateParameters(gs)
                cs.setNonStrokingColor(r, g, b)
                for (rect in ann.rects) {
                    val nr = rect.normalized()
                    val p1 = toPdfPoint(nr.left, nr.top, cropBox, rotation)
                    val p2 = toPdfPoint(nr.right, nr.top, cropBox, rotation)
                    val p3 = toPdfPoint(nr.right, nr.bottom, cropBox, rotation)
                    val p4 = toPdfPoint(nr.left, nr.bottom, cropBox, rotation)
                    cs.moveTo(p1.first, p1.second)
                    cs.lineTo(p2.first, p2.second)
                    cs.lineTo(p3.first, p3.second)
                    cs.lineTo(p4.first, p4.second)
                    cs.closePath()
                    cs.fill()
                }
                cs.restoreGraphicsState()
            }

            MarkupType.UNDERLINE -> {
                val visualHeight = if (rotation == 90 || rotation == 270) cropBox.width else cropBox.height
                cs.saveGraphicsState()
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(maxOf(1.5f, visualHeight * 0.0025f))
                for (rect in ann.rects) {
                    val nr = rect.normalized()
                    val y = (nr.bottom - nr.height * 0.08f).coerceIn(0f, 1f)
                    val start = toPdfPoint(nr.left, y, cropBox, rotation)
                    val end = toPdfPoint(nr.right, y, cropBox, rotation)
                    cs.moveTo(start.first, start.second)
                    cs.lineTo(end.first, end.second)
                    cs.stroke()
                }
                cs.restoreGraphicsState()
            }

            MarkupType.STRIKETHROUGH -> {
                val visualHeight = if (rotation == 90 || rotation == 270) cropBox.width else cropBox.height
                cs.saveGraphicsState()
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(maxOf(1.5f, visualHeight * 0.0025f))
                for (rect in ann.rects) {
                    val nr = rect.normalized()
                    val y = (nr.top + nr.bottom) / 2f
                    val start = toPdfPoint(nr.left, y, cropBox, rotation)
                    val end = toPdfPoint(nr.right, y, cropBox, rotation)
                    cs.moveTo(start.first, start.second)
                    cs.lineTo(end.first, end.second)
                    cs.stroke()
                }
                cs.restoreGraphicsState()
            }
        }
    }

    private fun drawStroke(
        cs: PDPageContentStream,
        cropBox: PDRectangle,
        rotation: Int,
        ann: PdfAnnotation.StrokeAnnotation
    ) {
        if (ann.points.size < 2) return
        val r = Color.red(ann.colorArgb) / 255f
        val g = Color.green(ann.colorArgb) / 255f
        val b = Color.blue(ann.colorArgb) / 255f
        val visualWidth = if (rotation == 90 || rotation == 270) cropBox.height else cropBox.width

        cs.saveGraphicsState()
        cs.setStrokingColor(r, g, b)
        cs.setLineCapStyle(1)
        cs.setLineJoinStyle(1)
        cs.setLineWidth((ann.strokeWidthNorm * visualWidth).coerceAtLeast(1f))

        val first = toPdfPoint(ann.points.first().x, ann.points.first().y, cropBox, rotation)
        cs.moveTo(first.first, first.second)
        for (i in 1 until ann.points.size) {
            val pt = toPdfPoint(ann.points[i].x, ann.points[i].y, cropBox, rotation)
            cs.lineTo(pt.first, pt.second)
        }
        cs.stroke()
        cs.restoreGraphicsState()
    }

    private fun drawText(
        cs: PDPageContentStream,
        cropBox: PDRectangle,
        rotation: Int,
        ann: PdfAnnotation.TextAnnotation
    ) {
        val lines = ann.text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return

        val r = Color.red(ann.colorArgb) / 255f
        val g = Color.green(ann.colorArgb) / 255f
        val b = Color.blue(ann.colorArgb) / 255f

        val visualHeight = if (rotation == 90 || rotation == 270) cropBox.width else cropBox.height
        val fontSize = (ann.fontSizeSp * (visualHeight / 800f)).coerceIn(8f, 48f)
        val lineStepNorm = (fontSize * 1.25f) / visualHeight.coerceAtLeast(1f)
        val theta = Math.toRadians(rotation.toDouble())

        cs.saveGraphicsState()
        cs.setNonStrokingColor(r, g, b)
        cs.setFont(PDType1Font.HELVETICA_BOLD, fontSize)

        lines.forEachIndexed { idx, line ->
            val safe = sanitizeWinAnsi(line)
            if (safe.isNotEmpty()) {
                val ny = (ann.y + idx * lineStepNorm).coerceIn(0f, 0.98f)
                val pos = toPdfPoint(ann.x, ny, cropBox, rotation)
                cs.beginText()
                cs.setTextMatrix(Matrix.getRotateInstance(theta, pos.first, pos.second))
                cs.showText(safe)
                cs.endText()
            }
        }
        cs.restoreGraphicsState()
    }

    private fun drawSignature(
        cs: PDPageContentStream,
        cropBox: PDRectangle,
        rotation: Int,
        ann: PdfAnnotation.SignatureAnnotation
    ) {
        val r = Color.red(ann.colorArgb) / 255f
        val g = Color.green(ann.colorArgb) / 255f
        val b = Color.blue(ann.colorArgb) / 255f
        val visualWidth = if (rotation == 90 || rotation == 270) cropBox.height else cropBox.width
        val rect = ann.rect.normalized()

        cs.saveGraphicsState()
        cs.setStrokingColor(r, g, b)
        cs.setLineCapStyle(1)
        cs.setLineJoinStyle(1)
        cs.setLineWidth((0.0045f * visualWidth).coerceAtLeast(1.2f))

        for (stroke in ann.strokes) {
            if (stroke.size < 2) continue
            val mapped = stroke.map { pt ->
                NormPoint(
                    x = rect.left + pt.x * rect.width,
                    y = rect.top + pt.y * rect.height
                )
            }
            val first = toPdfPoint(mapped.first().x, mapped.first().y, cropBox, rotation)
            cs.moveTo(first.first, first.second)
            for (i in 1 until mapped.size) {
                val p = toPdfPoint(mapped[i].x, mapped[i].y, cropBox, rotation)
                cs.lineTo(p.first, p.second)
            }
            cs.stroke()
        }
        cs.restoreGraphicsState()
    }

    private fun toPdfPoint(
        nx: Float,
        ny: Float,
        cropBox: PDRectangle,
        rotation: Int
    ): Pair<Float, Float> {
        val cx = nx.coerceIn(0f, 1f)
        val cy = ny.coerceIn(0f, 1f)
        val x0 = cropBox.lowerLeftX
        val y0 = cropBox.lowerLeftY
        val w = cropBox.width
        val h = cropBox.height

        return when (rotation) {
            90 -> Pair(x0 + cy * w, y0 + cx * h)
            180 -> Pair(x0 + (1f - cx) * w, y0 + cy * h)
            270 -> Pair(x0 + (1f - cy) * w, y0 + (1f - cx) * h)
            else -> Pair(x0 + cx * w, y0 + (1f - cy) * h)
        }
    }

    private fun sanitizeWinAnsi(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch.code in 32..126 -> sb.append(ch)
                ch.code in 160..255 -> sb.append(ch)
                ch == '\t' -> sb.append("  ")
                else -> sb.append('?')
            }
        }
        return sb.toString()
    }
}

