package com.pdfku.app.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

data class PageSpec(
    val originalIndex: Int,
    val extraRotationDegrees: Int = 0
)

object PdfPageManager {

    suspend fun applyPageOperations(
        sourceFile: File,
        password: String?,
        pageSpecs: List<PageSpec>,
        outputStream: OutputStream
    ) = withContext(Dispatchers.IO) {
        require(pageSpecs.isNotEmpty()) { "Minimal satu halaman harus tersisa" }

        val srcDoc = if (password.isNullOrEmpty()) {
            PDDocument.load(sourceFile)
        } else {
            PDDocument.load(sourceFile, password)
        }

        srcDoc.use { source ->
            if (source.isEncrypted) {
                source.isAllSecurityToBeRemoved = true
            }
            PDDocument().use { dest ->
                for (spec in pageSpecs) {
                    if (spec.originalIndex !in 0 until source.numberOfPages) continue
                    val srcPage = source.getPage(spec.originalIndex)
                    val imported = dest.importPage(srcPage)
                    val newRot = (((srcPage.rotation + spec.extraRotationDegrees) % 360) + 360) % 360
                    imported.rotation = newRot
                }
                dest.save(outputStream)
            }
        }
    }

    suspend fun mergePdfs(
        context: Context,
        uris: List<Uri>,
        outputStream: OutputStream
    ) = withContext(Dispatchers.IO) {
        require(uris.size >= 2) { "Pilih minimal 2 file PDF untuk digabung" }
        val streams = mutableListOf<InputStream>()
        try {
            val merger = PDFMergerUtility()
            merger.destinationStream = outputStream
            for (uri in uris) {
                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Gagal membaca salah satu file PDF")
                streams.add(input)
                merger.addSource(input)
            }
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
        } finally {
            streams.forEach { runCatching { it.close() } }
        }
    }

    fun parsePageRanges(spec: String, pageCount: Int): List<Int> {
        if (pageCount <= 0) return emptyList()
        val result = linkedSetOf<Int>()
        val tokens = spec.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        for (token in tokens) {
            if ('-' in token) {
                val parts = token.split('-').map { it.trim() }
                if (parts.size == 2) {
                    val start = parts[0].toIntOrNull()
                    val end = parts[1].toIntOrNull()
                    if (start != null && end != null) {
                        val range = if (start <= end) start..end else start downTo end
                        for (p in range) {
                            if (p in 1..pageCount) result.add(p - 1)
                        }
                    }
                }
            } else {
                val single = token.toIntOrNull()
                if (single != null && single in 1..pageCount) {
                    result.add(single - 1)
                }
            }
        }
        return result.toList()
    }
}

