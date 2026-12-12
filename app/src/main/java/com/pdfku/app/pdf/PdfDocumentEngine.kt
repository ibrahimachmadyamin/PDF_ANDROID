package com.pdfku.app.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import com.pdfku.app.model.NormRect
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class PdfPasswordRequiredException(val wrongPassword: Boolean) : Exception("Password required")

class PdfDocumentEngine(private val context: Context) {

    private val renderMutex = Mutex()
    private var parcelFd: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var workingFile: File? = null
    private var unlockedFile: File? = null
    private var currentPassword: String? = null
    private var pageAspectRatios: FloatArray = FloatArray(0)

    private val maxCacheBytes = (Runtime.getRuntime().maxMemory() / 5L).toInt()
        .coerceIn(16 * 1024 * 1024, 96 * 1024 * 1024)

    private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val regionCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    val pageCount: Int
        get() = pdfRenderer?.pageCount ?: 0

    fun getWorkingFile(): File? = unlockedFile ?: workingFile

    fun getOriginalCopyFile(): File? = workingFile

    fun getActivePassword(): String? = if (unlockedFile != null) null else currentPassword

    fun getPageAspectRatio(pageIndex: Int): Float {
        return pageAspectRatios.getOrElse(pageIndex) { 1.414f }
    }

    suspend fun openFromUri(uri: Uri, password: String? = null): String = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "working_pdf").apply { mkdirs() }
        val targetFile = File(workDir, "current_source.pdf")

        renderMutex.withLock {
            closeInternalLocked()
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("Tidak dapat membuka file PDF")

            openFromFileInternalLocked(targetFile, password)
        }
        resolveDisplayName(uri)
    }

    suspend fun openFromFile(file: File, password: String? = null) = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "working_pdf").apply { mkdirs() }
        val targetFile = File(workDir, "current_source.pdf")
        renderMutex.withLock {
            closeInternalLocked()
            if (file.absolutePath != targetFile.absolutePath) {
                file.copyTo(targetFile, overwrite = true)
            }
            openFromFileInternalLocked(targetFile, password)
        }
    }

    private fun openFromFileInternalLocked(sourceFile: File, password: String?) {
        workingFile = sourceFile
        currentPassword = password

        val pdDoc = try {
            if (password.isNullOrEmpty()) {
                PDDocument.load(sourceFile)
            } else {
                PDDocument.load(sourceFile, password)
            }
        } catch (_: InvalidPasswordException) {
            throw PdfPasswordRequiredException(wrongPassword = !password.isNullOrEmpty())
        }

        val renderTargetFile: File = pdDoc.use { doc ->
            if (doc.isEncrypted) {
                val workDir = File(context.cacheDir, "working_pdf").apply { mkdirs() }
                val decrypted = File(workDir, "current_unlocked.pdf")
                doc.isAllSecurityToBeRemoved = true
                doc.save(decrypted)
                unlockedFile = decrypted
                decrypted
            } else {
                unlockedFile = null
                sourceFile
            }
        }

        val pfd = ParcelFileDescriptor.open(renderTargetFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        parcelFd = pfd
        pdfRenderer = renderer

        val count = renderer.pageCount
        val ratios = FloatArray(count)
        for (i in 0 until count) {
            renderer.openPage(i).use { page ->
                val w = page.width.coerceAtLeast(1)
                val h = page.height.coerceAtLeast(1)
                ratios[i] = h.toFloat() / w.toFloat()
            }
        }
        pageAspectRatios = ratios
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val safeWidth = targetWidthPx.coerceIn(200, 2560)
        val key = "${pageIndex}_$safeWidth"
        bitmapCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        renderMutex.withLock {
            bitmapCache.get(key)?.let { cached ->
                if (!cached.isRecycled) return@withLock cached
            }
            val renderer = pdfRenderer ?: return@withLock null
            if (pageIndex !in 0 until renderer.pageCount) return@withLock null

            renderer.openPage(pageIndex).use { page ->
                val ratio = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                var outWidth = safeWidth
                var outHeight = (outWidth * ratio).toInt().coerceAtLeast(200)
                val maxDim = maxOf(outWidth, outHeight)
                if (maxDim > 3840) {
                    val scaleDown = 3840f / maxDim
                    outWidth = (outWidth * scaleDown).toInt().coerceAtLeast(100)
                    outHeight = (outHeight * scaleDown).toInt().coerceAtLeast(100)
                }

                try {
                    val bitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmapCache.put(key, bitmap)
                    bitmap
                } catch (_: OutOfMemoryError) {
                    bitmapCache.evictAll()
                    regionCache.evictAll()
                    val fallbackW = (outWidth / 2).coerceAtLeast(200)
                    val fallbackH = (outHeight / 2).coerceAtLeast(200)
                    val fallback = Bitmap.createBitmap(fallbackW, fallbackH, Bitmap.Config.ARGB_8888)
                    fallback.eraseColor(Color.WHITE)
                    page.render(fallback, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmapCache.put(key, fallback)
                    fallback
                }
            }
        }
    }

    suspend fun renderPageRegion(
        pageIndex: Int,
        crop: NormRect,
        targetWidthPx: Int,
        targetHeightPx: Int
    ): Bitmap? = withContext(Dispatchers.IO) {
        val norm = crop.normalized()
        if (norm.width <= 0.005f || norm.height <= 0.005f) return@withContext null

        var outW = targetWidthPx.coerceAtLeast(64)
        var outH = targetHeightPx.coerceAtLeast(64)
        val maxDim = maxOf(outW, outH)
        if (maxDim > 2800) {
            val scaleDown = 2800f / maxDim
            outW = (outW * scaleDown).toInt().coerceAtLeast(64)
            outH = (outH * scaleDown).toInt().coerceAtLeast(64)
        }

        val key = "${pageIndex}_${(norm.left * 1000).toInt()}_${(norm.top * 1000).toInt()}_" +
            "${(norm.right * 1000).toInt()}_${(norm.bottom * 1000).toInt()}_${outW}x${outH}"

        regionCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        renderMutex.withLock {
            regionCache.get(key)?.let { cached ->
                if (!cached.isRecycled) return@withLock cached
            }
            val renderer = pdfRenderer ?: return@withLock null
            if (pageIndex !in 0 until renderer.pageCount) return@withLock null

            renderer.openPage(pageIndex).use { page ->
                val pageW = page.width.coerceAtLeast(1).toFloat()
                val pageH = page.height.coerceAtLeast(1).toFloat()
                val matrix = Matrix().apply {
                    postTranslate(-norm.left * pageW, -norm.top * pageH)
                    postScale(
                        outW.toFloat() / (norm.width * pageW),
                        outH.toFloat() / (norm.height * pageH)
                    )
                }
                try {
                    val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    regionCache.put(key, bitmap)
                    bitmap
                } catch (_: OutOfMemoryError) {
                    regionCache.evictAll()
                    bitmapCache.evictAll()
                    null
                }
            }
        }
    }

    suspend fun renderThumbnail(pageIndex: Int): Bitmap? {
        return renderPage(pageIndex, 360)
    }

    fun clearCache() {
        bitmapCache.evictAll()
        regionCache.evictAll()
    }

    fun resolveDisplayName(uri: Uri): String {
        var name: String? = null
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) name = cursor.getString(idx)
                    }
                }
        }
        if (name.isNullOrBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')
        }
        return name?.takeIf { it.isNotBlank() } ?: "Dokumen.pdf"
    }

    private fun closeInternalLocked() {
        bitmapCache.evictAll()
        regionCache.evictAll()
        runCatching { pdfRenderer?.close() }
        runCatching { parcelFd?.close() }
        pdfRenderer = null
        parcelFd = null
        pageAspectRatios = FloatArray(0)
    }

    fun close() {
        runBlocking {
            renderMutex.withLock {
                closeInternalLocked()
            }
        }
    }
}

