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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import java.util.concurrent.atomic.AtomicInteger

class PdfPasswordRequiredException(val wrongPassword: Boolean) : Exception("Password required")

data class CachedPdfBitmap(
    val bitmap: Bitmap,
    val imageBitmap: ImageBitmap
)

class PdfDocumentEngine(private val context: Context) {

    private val renderMutex = Mutex()
    private val activeForegroundRenders = AtomicInteger(0)
    private var parcelFd: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var workingFile: File? = null
    private var unlockedFile: File? = null
    private var currentPassword: String? = null
    @Volatile
    private var pageAspectRatios: FloatArray = FloatArray(0)

    private val bitmapCacheBytes = (Runtime.getRuntime().maxMemory() / 3L).toInt()
        .coerceIn(64 * 1024 * 1024, 240 * 1024 * 1024)

    private val regionCacheBytes = (Runtime.getRuntime().maxMemory() / 4L).toInt()
        .coerceIn(64 * 1024 * 1024, 180 * 1024 * 1024)

    private val bitmapCache = object : LruCache<String, CachedPdfBitmap>(bitmapCacheBytes) {
        override fun sizeOf(key: String, value: CachedPdfBitmap): Int = value.bitmap.byteCount
    }

    private val regionCache = object : LruCache<String, CachedPdfBitmap>(regionCacheBytes) {
        override fun sizeOf(key: String, value: CachedPdfBitmap): Int = value.bitmap.byteCount
    }

    private val latestPerPage = LruCache<Int, CachedPdfBitmap>(32)

    val pageCount: Int
        get() = pdfRenderer?.pageCount ?: 0

    fun getWorkingFile(): File? = unlockedFile ?: workingFile

    fun getOriginalCopyFile(): File? = workingFile

    fun getActivePassword(): String? = if (unlockedFile != null) null else currentPassword

    fun getPageAspectRatio(pageIndex: Int): Float {
        return pageAspectRatios.getOrElse(pageIndex) { 1.414f }
    }

    fun getCachedPage(pageIndex: Int, targetWidthPx: Int): CachedPdfBitmap? {
        val safeWidth = targetWidthPx.coerceIn(200, 2560)
        val cached = bitmapCache.get("${pageIndex}_$safeWidth")
        return cached?.takeIf { !it.bitmap.isRecycled }
    }

    fun getAnyCachedForPage(pageIndex: Int): CachedPdfBitmap? {
        val cached = latestPerPage.get(pageIndex)
        return cached?.takeIf { !it.bitmap.isRecycled }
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

        // Fast path: try opening unencrypted PDFs directly via native PdfRenderer (~10ms via mmap)
        if (password.isNullOrEmpty()) {
            var directPfd: ParcelFileDescriptor? = null
            try {
                directPfd = ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val directRenderer = PdfRenderer(directPfd)
                unlockedFile = null
                attachRenderer(directPfd, directRenderer)
                return
            } catch (_: SecurityException) {
                runCatching { directPfd?.close() }
                // Encrypted PDF — fall through to PDFBox decryption / password check
            } catch (e: Exception) {
                runCatching { directPfd?.close() }
                throw e
            }
        }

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
        attachRenderer(pfd, renderer)
    }

    private fun attachRenderer(pfd: ParcelFileDescriptor, renderer: PdfRenderer) {
        parcelFd = pfd
        pdfRenderer = renderer

        val count = renderer.pageCount
        val ratios = FloatArray(count) { 1.414f }
        val inspectCount = minOf(count, 10)
        for (i in 0 until inspectCount) {
            renderer.openPage(i).use { page ->
                val w = page.width.coerceAtLeast(1)
                val h = page.height.coerceAtLeast(1)
                ratios[i] = h.toFloat() / w.toFloat()
            }
        }
        if (inspectCount > 0 && count > inspectCount) {
            val defaultRatio = ratios[0]
            for (i in inspectCount until count) {
                ratios[i] = defaultRatio
            }
        }
        pageAspectRatios = ratios
    }

    suspend fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int,
        isPrefetch: Boolean = false
    ): CachedPdfBitmap? = withContext(Dispatchers.IO) {
        val safeWidth = targetWidthPx.coerceIn(200, 2560)
        val key = "${pageIndex}_$safeWidth"
        bitmapCache.get(key)?.let { cached ->
            if (!cached.bitmap.isRecycled) return@withContext cached
        }

        if (isPrefetch && activeForegroundRenders.get() > 0) {
            return@withContext null
        }

        if (!isPrefetch) activeForegroundRenders.incrementAndGet()
        try {
            renderMutex.withLock {
                if (isPrefetch && activeForegroundRenders.get() > 0) {
                    return@withLock null
                }
                bitmapCache.get(key)?.let { cached ->
                    if (!cached.bitmap.isRecycled) return@withLock cached
                }
                val renderer = pdfRenderer ?: return@withLock null
                if (pageIndex !in 0 until renderer.pageCount) return@withLock null

                renderer.openPage(pageIndex).use { page ->
                    val ratio = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                    if (pageIndex in pageAspectRatios.indices) {
                        pageAspectRatios[pageIndex] = ratio
                    }
                    var outWidth = safeWidth
                    var outHeight = (outWidth * ratio).toInt().coerceAtLeast(200)
                    val maxDim = maxOf(outWidth, outHeight)
                    if (maxDim > 3840) {
                        val scaleDown = 3840f / maxDim
                        outWidth = (outWidth * scaleDown).toInt().coerceAtLeast(100)
                        outHeight = (outHeight * scaleDown).toInt().coerceAtLeast(100)
                    }

                    val cached = try {
                        val bitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap.toCached()
                    } catch (_: OutOfMemoryError) {
                        bitmapCache.evictAll()
                        regionCache.evictAll()
                        latestPerPage.evictAll()
                        val fallbackW = (outWidth / 2).coerceAtLeast(200)
                        val fallbackH = (outHeight / 2).coerceAtLeast(200)
                        val fallback = Bitmap.createBitmap(fallbackW, fallbackH, Bitmap.Config.ARGB_8888)
                        fallback.eraseColor(Color.WHITE)
                        page.render(fallback, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        fallback.toCached()
                    }

                    bitmapCache.put(key, cached)
                    latestPerPage.put(pageIndex, cached)
                    cached
                }
            }
        } finally {
            if (!isPrefetch) activeForegroundRenders.decrementAndGet()
        }
    }

    suspend fun renderPageRegion(
        pageIndex: Int,
        crop: NormRect,
        targetWidthPx: Int,
        targetHeightPx: Int
    ): CachedPdfBitmap? = withContext(Dispatchers.IO) {
        val norm = crop.normalized()
        if (norm.width <= 0.0002f || norm.height <= 0.0002f) return@withContext null

        var outW = targetWidthPx.coerceAtLeast(32)
        var outH = targetHeightPx.coerceAtLeast(32)
        val maxDim = maxOf(outW, outH)
        if (maxDim > 2800) {
            val scaleDown = 2800f / maxDim
            outW = (outW * scaleDown).toInt().coerceAtLeast(32)
            outH = (outH * scaleDown).toInt().coerceAtLeast(32)
        }

        val key = "${pageIndex}_${(norm.left * 10000).toInt()}_${(norm.top * 10000).toInt()}_" +
            "${(norm.right * 10000).toInt()}_${(norm.bottom * 10000).toInt()}_${outW}x${outH}"

        regionCache.get(key)?.let { cached ->
            if (!cached.bitmap.isRecycled) return@withContext cached
        }

        activeForegroundRenders.incrementAndGet()
        try {
            renderMutex.withLock {
                regionCache.get(key)?.let { cached ->
                    if (!cached.bitmap.isRecycled) return@withLock cached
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
                        val cached = bitmap.toCached()
                        regionCache.put(key, cached)
                        cached
                    } catch (_: OutOfMemoryError) {
                        regionCache.evictAll()
                        bitmapCache.evictAll()
                        latestPerPage.evictAll()
                        null
                    }
                }
            }
        } finally {
            activeForegroundRenders.decrementAndGet()
        }
    }

    suspend fun renderThumbnail(pageIndex: Int): Bitmap? {
        return renderPage(pageIndex, 360)?.bitmap
    }

    fun clearCache() {
        bitmapCache.evictAll()
        regionCache.evictAll()
        latestPerPage.evictAll()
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
        latestPerPage.evictAll()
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

    private fun Bitmap.toCached(): CachedPdfBitmap {
        prepareToDraw()
        return CachedPdfBitmap(this, this.asImageBitmap())
    }
}
