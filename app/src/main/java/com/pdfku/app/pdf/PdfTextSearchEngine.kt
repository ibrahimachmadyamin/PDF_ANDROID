package com.pdfku.app.pdf

import com.pdfku.app.model.NormRect
import com.pdfku.app.model.OutlineEntry
import com.pdfku.app.model.SearchMatch
import com.pdfku.app.model.TextBox
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.StringWriter

object PdfTextSearchEngine {

    private data class CharEntry(
        val char: Char,
        val rect: NormRect
    )

    private class BoxCapturingStripper(
        private val pageWidth: Float,
        private val pageHeight: Float
    ) : PDFTextStripper() {

        val chars = mutableListOf<CharEntry>()
        val words = mutableListOf<TextBox>()

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            super.writeString(text, textPositions)
            if (textPositions.isEmpty() || pageWidth <= 0f || pageHeight <= 0f) return

            val wordBuf = StringBuilder()
            var wLeft = Float.MAX_VALUE
            var wTop = Float.MAX_VALUE
            var wRight = -Float.MAX_VALUE
            var wBottom = -Float.MAX_VALUE

            fun flushWord() {
                val str = wordBuf.toString().trim()
                if (str.isNotEmpty() && wLeft < wRight && wTop < wBottom) {
                    words.add(
                        TextBox(
                            text = str,
                            rect = NormRect(
                                left = (wLeft / pageWidth).coerceIn(0f, 1f),
                                top = (wTop / pageHeight).coerceIn(0f, 1f),
                                right = (wRight / pageWidth).coerceIn(0f, 1f),
                                bottom = (wBottom / pageHeight).coerceIn(0f, 1f)
                            )
                        )
                    )
                }
                wordBuf.clear()
                wLeft = Float.MAX_VALUE
                wTop = Float.MAX_VALUE
                wRight = -Float.MAX_VALUE
                wBottom = -Float.MAX_VALUE
            }

            for (pos in textPositions) {
                val u = pos.unicode ?: continue
                if (u.isEmpty()) continue

                val x = pos.xDirAdj
                val yBaseline = pos.yDirAdj
                val h = pos.heightDir.coerceAtLeast(4f)
                val w = pos.widthDirAdj.coerceAtLeast(1f)
                val top = yBaseline - h * 1.05f
                val bottom = yBaseline + h * 0.25f

                val normRect = NormRect(
                    left = (x / pageWidth).coerceIn(0f, 1f),
                    top = (top / pageHeight).coerceIn(0f, 1f),
                    right = ((x + w) / pageWidth).coerceIn(0f, 1f),
                    bottom = (bottom / pageHeight).coerceIn(0f, 1f)
                )

                for (ch in u) {
                    chars.add(CharEntry(ch, normRect))
                    if (ch.isWhitespace()) {
                        flushWord()
                    } else {
                        wordBuf.append(ch)
                        wLeft = minOf(wLeft, x)
                        wTop = minOf(wTop, top)
                        wRight = maxOf(wRight, x + w)
                        wBottom = maxOf(wBottom, bottom)
                    }
                }
            }
            flushWord()
        }
    }

    suspend fun extractPageWordBoxes(
        file: File,
        password: String?,
        pageIndex: Int
    ): List<TextBox> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext emptyList()
        runCatching {
            loadDoc(file, password).use { doc ->
                if (pageIndex !in 0 until doc.numberOfPages) return@use emptyList()
                val page = doc.getPage(pageIndex)
                val box = page.cropBox
                val rot = ((page.rotation % 360) + 360) % 360
                val visualW = if (rot == 90 || rot == 270) box.height else box.width
                val visualH = if (rot == 90 || rot == 270) box.width else box.height

                val stripper = BoxCapturingStripper(visualW, visualH).apply {
                    sortByPosition = true
                    startPage = pageIndex + 1
                    endPage = pageIndex + 1
                }
                stripper.writeText(doc, StringWriter())
                stripper.words
            }
        }.getOrDefault(emptyList())
    }

    suspend fun searchDocument(
        file: File,
        password: String?,
        query: String
    ): List<SearchMatch> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !file.exists()) return@withContext emptyList()
        val needle = trimmed.lowercase()

        runCatching {
            loadDoc(file, password).use { doc ->
                val results = mutableListOf<SearchMatch>()
                for (pageIndex in 0 until doc.numberOfPages) {
                    val page = doc.getPage(pageIndex)
                    val box = page.cropBox
                    val rot = ((page.rotation % 360) + 360) % 360
                    val visualW = if (rot == 90 || rot == 270) box.height else box.width
                    val visualH = if (rot == 90 || rot == 270) box.width else box.height

                    val stripper = BoxCapturingStripper(visualW, visualH).apply {
                        sortByPosition = true
                        startPage = pageIndex + 1
                        endPage = pageIndex + 1
                    }
                    stripper.writeText(doc, StringWriter())

                    val chars = stripper.chars
                    if (chars.isEmpty()) continue

                    val pageText = buildString(chars.size) {
                        chars.forEach { append(it.char) }
                    }
                    val lowerText = pageText.lowercase()

                    var searchFrom = 0
                    while (searchFrom < lowerText.length) {
                        val hitIndex = lowerText.indexOf(needle, searchFrom)
                        if (hitIndex < 0 || hitIndex >= chars.size) break

                        val endIndex = (hitIndex + needle.length).coerceAtMost(chars.size)
                        if (hitIndex >= endIndex) break
                        val matchRects = mergeLineRects(chars.subList(hitIndex, endIndex).map { it.rect })
                        val snippetStart = (hitIndex - 18).coerceAtLeast(0)
                        val snippetEnd = (endIndex + 22).coerceAtMost(pageText.length)
                        val snippet = pageText.substring(snippetStart, snippetEnd)
                            .replace('\n', ' ')
                            .trim()

                        if (matchRects.isNotEmpty()) {
                            results.add(
                                SearchMatch(
                                    pageIndex = pageIndex,
                                    rects = matchRects,
                                    snippet = snippet
                                )
                            )
                        }
                        searchFrom = hitIndex + needle.length.coerceAtLeast(1)
                    }
                }
                results
            }
        }.getOrDefault(emptyList())
    }

    suspend fun extractOutline(file: File, password: String?): List<OutlineEntry> =
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext emptyList()
            runCatching {
                loadDoc(file, password).use { doc ->
                    val outline = doc.documentCatalog?.documentOutline ?: return@use emptyList()
                    val entries = mutableListOf<OutlineEntry>()
                    fun walk(item: PDOutlineItem?, level: Int) {
                        var current = item
                        while (current != null && entries.size < 300) {
                            val title = current.title?.trim().orEmpty()
                            val destPage = runCatching { current?.findDestinationPage(doc) }.getOrNull()
                            val pageIndex = if (destPage != null) {
                                doc.pages.indexOf(destPage).coerceAtLeast(0)
                            } else {
                                0
                            }
                            if (title.isNotEmpty()) {
                                entries.add(OutlineEntry(title = title, pageIndex = pageIndex, level = level))
                            }
                            walk(current.firstChild, level + 1)
                            current = current.nextSibling
                        }
                    }
                    walk(outline.firstChild, 0)
                    entries
                }
            }.getOrDefault(emptyList())
        }

    private fun mergeLineRects(rects: List<NormRect>): List<NormRect> {
        if (rects.isEmpty()) return emptyList()
        val merged = mutableListOf<NormRect>()
        var current = rects.first()
        for (i in 1 until rects.size) {
            val next = rects[i]
            val sameLine = kotlin.math.abs(current.top - next.top) < 0.02f &&
                kotlin.math.abs(current.bottom - next.bottom) < 0.02f
            if (sameLine) {
                current = NormRect(
                    left = minOf(current.left, next.left),
                    top = minOf(current.top, next.top),
                    right = maxOf(current.right, next.right),
                    bottom = maxOf(current.bottom, next.bottom)
                )
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    private fun loadDoc(file: File, password: String?): PDDocument {
        return if (password.isNullOrEmpty()) {
            PDDocument.load(file)
        } else {
            PDDocument.load(file, password)
        }
    }
}

