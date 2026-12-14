package com.pdfku.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pdfku.app.data.RecentFilesRepository
import com.pdfku.app.data.SignatureRepository
import com.pdfku.app.model.AppThemeMode
import com.pdfku.app.model.EditTool
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.NormRect
import com.pdfku.app.model.OutlineEntry
import com.pdfku.app.model.PdfAnnotation
import com.pdfku.app.model.ReadingMode
import com.pdfku.app.model.RecentFile
import com.pdfku.app.model.SavedSignature
import com.pdfku.app.model.SearchMatch
import com.pdfku.app.model.TextBox
import com.pdfku.app.pdf.CachedPdfBitmap
import com.pdfku.app.pdf.PageSpec
import com.pdfku.app.pdf.PdfAnnotationSaver
import com.pdfku.app.pdf.PdfDocumentEngine
import com.pdfku.app.pdf.PdfPageManager
import com.pdfku.app.pdf.PdfPasswordRequiredException
import com.pdfku.app.pdf.PdfPrintAdapter
import com.pdfku.app.pdf.PdfTextSearchEngine
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed interface DocumentUiState {
    data object Idle : DocumentUiState
    data object Loading : DocumentUiState
    data class PasswordRequired(val uri: Uri, val wrongPassword: Boolean) : DocumentUiState
    data class Loaded(
        val uri: Uri?,
        val displayName: String,
        val pageCount: Int,
        val initialPage: Int,
        val docVersion: Long
    ) : DocumentUiState
    data class Error(val message: String) : DocumentUiState
}

data class ViewerControlState(
    val currentPage: Int = 0,
    val readingMode: ReadingMode = ReadingMode.NORMAL,
    val isSearchOpen: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val searchMatches: List<SearchMatch> = emptyList(),
    val currentMatchIndex: Int = 0,
    val searchScrollTrigger: Pair<Long, Int>? = null,
    val outline: List<OutlineEntry> = emptyList(),
    val isEditMode: Boolean = false,
    val activeTool: EditTool = EditTool.HIGHLIGHT,
    val selectedColorArgb: Int = 0xFFFFEB3B.toInt(),
    val strokeWidthNorm: Float = 0.005f,
    val annotationsByPage: Map<Int, List<PdfAnnotation>> = emptyMap(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val selectedSignature: SavedSignature? = null,
    val isBusySaving: Boolean = false,
    val statusMessage: String? = null
)

class PdfViewerViewModel(application: Application) : AndroidViewModel(application) {

    private val recentRepo = RecentFilesRepository(application)
    private val signatureRepo = SignatureRepository(application)
    private val engine = PdfDocumentEngine(application)

    private val _themeMode = MutableStateFlow(recentRepo.getThemeMode())
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _recentFiles = MutableStateFlow(recentRepo.getRecentFiles())
    val recentFiles: StateFlow<List<RecentFile>> = _recentFiles.asStateFlow()

    private val _savedSignatures = MutableStateFlow(signatureRepo.getSignatures())
    val savedSignatures: StateFlow<List<SavedSignature>> = _savedSignatures.asStateFlow()

    private val _docState = MutableStateFlow<DocumentUiState>(DocumentUiState.Idle)
    val docState: StateFlow<DocumentUiState> = _docState.asStateFlow()

    private val _viewerState = MutableStateFlow(ViewerControlState())
    val viewerState: StateFlow<ViewerControlState> = _viewerState.asStateFlow()

    private var currentUri: Uri? = null
    private var currentDisplayName: String = "Dokumen.pdf"
    private var currentPassword: String? = null
    private var docVersionCounter = 0L
    private var searchTriggerCounter = 0L

    private val undoStack = ArrayDeque<Map<Int, List<PdfAnnotation>>>()
    private val redoStack = ArrayDeque<Map<Int, List<PdfAnnotation>>>()
    private val wordBoxCache = mutableMapOf<Int, List<TextBox>>()
    private var searchJob: Job? = null
    private var pageSaveJob: Job? = null

    fun cycleThemeMode() {
        val next = when (_themeMode.value) {
            AppThemeMode.SYSTEM -> AppThemeMode.LIGHT
            AppThemeMode.LIGHT -> AppThemeMode.DARK
            AppThemeMode.DARK -> AppThemeMode.SYSTEM
        }
        recentRepo.setThemeMode(next)
        _themeMode.value = next
    }

    fun refreshRecentFiles() {
        _recentFiles.value = recentRepo.getRecentFiles()
    }

    fun removeRecentFile(uriString: String) {
        recentRepo.removeRecentFile(uriString)
        refreshRecentFiles()
    }

    fun openDocument(uri: Uri, password: String? = null) {
        viewModelScope.launch {
            _docState.value = DocumentUiState.Loading
            runCatching {
                try {
                    getApplication<Application>().contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: Exception) {
                    try {
                        getApplication<Application>().contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {
                        // Transient content URIs (e.g. Share / Open With) may not support persistable permission
                    }
                }

                val name = engine.openFromUri(uri, password)
                val count = engine.pageCount
                val lastPage = recentRepo.getLastPageForUri(uri.toString())
                    .coerceIn(0, (count - 1).coerceAtLeast(0))

                currentUri = uri
                currentDisplayName = name
                currentPassword = password
                resetEditingState()
                wordBoxCache.clear()

                recentRepo.upsertRecentFile(
                    RecentFile(
                        uriString = uri.toString(),
                        displayName = name,
                        lastPage = lastPage,
                        pageCount = count,
                        lastOpenedAt = System.currentTimeMillis()
                    )
                )
                refreshRecentFiles()

                val ver = ++docVersionCounter
                _viewerState.update {
                    it.copy(
                        currentPage = lastPage,
                        isSearchOpen = false,
                        searchQuery = "",
                        hasSearched = false,
                        searchMatches = emptyList(),
                        currentMatchIndex = 0,
                        searchScrollTrigger = null,
                        outline = emptyList(),
                        isEditMode = false
                    )
                }
                _docState.value = DocumentUiState.Loaded(
                    uri = uri,
                    displayName = name,
                    pageCount = count,
                    initialPage = lastPage,
                    docVersion = ver
                )

                // Load outline in background
                engine.getWorkingFile()?.let { file ->
                    val outline = PdfTextSearchEngine.extractOutline(file, engine.getActivePassword())
                    _viewerState.update { s -> s.copy(outline = outline) }
                }
            }.onFailure { err ->
                if (err is PdfPasswordRequiredException) {
                    _docState.value = DocumentUiState.PasswordRequired(uri, err.wrongPassword)
                } else {
                    _docState.value = DocumentUiState.Error(
                        err.message ?: "Gagal membuka dokumen PDF"
                    )
                }
            }
        }
    }

    fun closeDocument() {
        searchJob?.cancel()
        pageSaveJob?.cancel()
        engine.close()
        currentUri = null
        currentPassword = null
        wordBoxCache.clear()
        resetEditingState()
        refreshRecentFiles()
        _docState.value = DocumentUiState.Idle
    }

    fun onPageChanged(pageIndex: Int) {
        val count = engine.pageCount
        if (count <= 0) return
        val clamped = pageIndex.coerceIn(0, count - 1)
        if (_viewerState.value.currentPage != clamped) {
            _viewerState.update { it.copy(currentPage = clamped) }
            currentUri?.toString()?.let { uriStr ->
                pageSaveJob?.cancel()
                pageSaveJob = viewModelScope.launch(Dispatchers.IO) {
                    delay(400)
                    recentRepo.updateLastPage(uriStr, clamped, count)
                }
            }
        }
    }

    fun getPageAspectRatio(pageIndex: Int): Float = engine.getPageAspectRatio(pageIndex)

    fun getCachedPage(pageIndex: Int, targetWidthPx: Int): CachedPdfBitmap? {
        return engine.getCachedPage(pageIndex, targetWidthPx)
    }

    fun getAnyCachedForPage(pageIndex: Int): CachedPdfBitmap? {
        return engine.getAnyCachedForPage(pageIndex)
    }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): CachedPdfBitmap? {
        return engine.renderPage(pageIndex, targetWidthPx, isPrefetch = false)
    }

    suspend fun prefetchPage(pageIndex: Int, targetWidthPx: Int) {
        engine.renderPage(pageIndex, targetWidthPx, isPrefetch = true)
    }

    suspend fun renderPageRegion(
        pageIndex: Int,
        crop: NormRect,
        targetWidthPx: Int,
        targetHeightPx: Int
    ): CachedPdfBitmap? {
        return engine.renderPageRegion(pageIndex, crop, targetWidthPx, targetHeightPx)
    }

    suspend fun renderThumbnail(pageIndex: Int): Bitmap? {
        return engine.renderThumbnail(pageIndex)
    }

    suspend fun getPageWordBoxes(pageIndex: Int): List<TextBox> {
        wordBoxCache[pageIndex]?.let { return it }
        val file = engine.getWorkingFile() ?: return emptyList()
        val boxes = PdfTextSearchEngine.extractPageWordBoxes(file, engine.getActivePassword(), pageIndex)
        wordBoxCache[pageIndex] = boxes
        return boxes
    }

    fun setReadingMode(mode: ReadingMode) {
        _viewerState.update { it.copy(readingMode = mode) }
    }

    fun toggleSearch() {
        val willOpen = !_viewerState.value.isSearchOpen
        _viewerState.update {
            it.copy(
                isSearchOpen = willOpen,
                searchQuery = if (willOpen) it.searchQuery else "",
                hasSearched = if (willOpen) it.hasSearched else false,
                searchMatches = if (willOpen) it.searchMatches else emptyList(),
                currentMatchIndex = 0,
                searchScrollTrigger = null
            )
        }
    }

    fun updateSearchQuery(query: String) {
        _viewerState.update { it.copy(searchQuery = query, hasSearched = false) }
    }

    fun runSearch() {
        val query = _viewerState.value.searchQuery.trim()
        val file = engine.getWorkingFile() ?: return
        if (query.isEmpty()) {
            _viewerState.update {
                it.copy(
                    searchMatches = emptyList(),
                    currentMatchIndex = 0,
                    searchScrollTrigger = null,
                    hasSearched = false
                )
            }
            return
        }
        val activePage = _viewerState.value.currentPage
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _viewerState.update { it.copy(isSearching = true, hasSearched = false) }
            val matches = PdfTextSearchEngine.searchDocument(file, engine.getActivePassword(), query)
            val startIdx = if (matches.isEmpty()) 0 else {
                val forwardIdx = matches.indexOfFirst { it.pageIndex >= activePage }
                if (forwardIdx >= 0) forwardIdx else 0
            }
            val trigger = if (matches.isNotEmpty()) {
                ++searchTriggerCounter to matches[startIdx].pageIndex
            } else null
            _viewerState.update {
                it.copy(
                    isSearching = false,
                    hasSearched = true,
                    searchMatches = matches,
                    currentMatchIndex = startIdx,
                    searchScrollTrigger = trigger
                )
            }
        }
    }

    fun nextSearchMatch(): Int? {
        val matches = _viewerState.value.searchMatches
        if (matches.isEmpty()) return null
        val next = (_viewerState.value.currentMatchIndex + 1) % matches.size
        _viewerState.update { it.copy(currentMatchIndex = next) }
        return matches[next].pageIndex
    }

    fun prevSearchMatch(): Int? {
        val matches = _viewerState.value.searchMatches
        if (matches.isEmpty()) return null
        val prev = (_viewerState.value.currentMatchIndex - 1 + matches.size) % matches.size
        _viewerState.update { it.copy(currentMatchIndex = prev) }
        return matches[prev].pageIndex
    }

    fun toggleEditMode(enabled: Boolean? = null) {
        val next = enabled ?: !_viewerState.value.isEditMode
        _viewerState.update {
            it.copy(
                isEditMode = next,
                activeTool = if (next && it.activeTool == EditTool.NONE) EditTool.HIGHLIGHT else it.activeTool
            )
        }
    }

    fun selectEditTool(tool: EditTool) {
        val defaultColor = when (tool) {
            EditTool.HIGHLIGHT -> 0xFFFFEB3B.toInt()
            EditTool.UNDERLINE -> 0xFF1E88E5.toInt()
            EditTool.STRIKETHROUGH -> 0xFFE53935.toInt()
            EditTool.PEN -> 0xFFE53935.toInt()
            EditTool.TEXT -> 0xFF1565C0.toInt()
            EditTool.SIGNATURE -> 0xFF111111.toInt()
            else -> _viewerState.value.selectedColorArgb
        }
        _viewerState.update {
            it.copy(
                activeTool = tool,
                selectedColorArgb = if (tool != EditTool.ERASER && tool != EditTool.NONE) {
                    defaultColor
                } else {
                    it.selectedColorArgb
                }
            )
        }
    }

    fun selectColor(colorArgb: Int) {
        _viewerState.update { it.copy(selectedColorArgb = colorArgb) }
    }

    fun selectStrokeWidth(widthNorm: Float) {
        _viewerState.update { it.copy(strokeWidthNorm = widthNorm) }
    }

    fun selectSignatureForPlacement(signature: SavedSignature) {
        _viewerState.update {
            it.copy(
                selectedSignature = signature,
                activeTool = EditTool.SIGNATURE,
                isEditMode = true
            )
        }
    }

    fun saveNewSignature(name: String, strokes: List<List<NormPoint>>) {
        if (strokes.isEmpty()) return
        val sig = SavedSignature(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Tanda Tangan" },
            strokes = strokes
        )
        signatureRepo.saveSignature(sig)
        _savedSignatures.value = signatureRepo.getSignatures()
        selectSignatureForPlacement(sig)
    }

    fun deleteSavedSignature(id: String) {
        signatureRepo.deleteSignature(id)
        _savedSignatures.value = signatureRepo.getSignatures()
        if (_viewerState.value.selectedSignature?.id == id) {
            _viewerState.update { it.copy(selectedSignature = null) }
        }
    }

    fun addAnnotation(annotation: PdfAnnotation) {
        pushUndoSnapshot()
        val currentMap = _viewerState.value.annotationsByPage.toMutableMap()
        val pageList = currentMap[annotation.pageIndex].orEmpty() + annotation
        currentMap[annotation.pageIndex] = pageList
        _viewerState.update {
            it.copy(
                annotationsByPage = currentMap,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false,
                hasUnsavedChanges = true
            )
        }
    }

    fun updateAnnotation(updated: PdfAnnotation) {
        val currentList = _viewerState.value.annotationsByPage[updated.pageIndex].orEmpty()
        if (currentList.none { it.id == updated.id }) return
        pushUndoSnapshot()
        val currentMap = _viewerState.value.annotationsByPage.toMutableMap()
        currentMap[updated.pageIndex] = currentList.map { if (it.id == updated.id) updated else it }
        _viewerState.update {
            it.copy(
                annotationsByPage = currentMap,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false,
                hasUnsavedChanges = true
            )
        }
    }

    fun deleteAnnotationById(pageIndex: Int, id: String) {
        val existing = _viewerState.value.annotationsByPage[pageIndex].orEmpty()
        val remaining = existing.filterNot { it.id == id }
        if (remaining.size == existing.size) return
        pushUndoSnapshot()
        val currentMap = _viewerState.value.annotationsByPage.toMutableMap()
        if (remaining.isEmpty()) {
            currentMap.remove(pageIndex)
        } else {
            currentMap[pageIndex] = remaining
        }
        _viewerState.update {
            it.copy(
                annotationsByPage = currentMap,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false,
                hasUnsavedChanges = currentMap.values.any { list -> list.isNotEmpty() }
            )
        }
    }

    fun eraseAnnotationsNear(pageIndex: Int, point: NormPoint) {
        val existing = _viewerState.value.annotationsByPage[pageIndex].orEmpty()
        if (existing.isEmpty()) return

        val remaining = existing.filterNot { ann -> isPointNearAnnotation(point, ann) }
        if (remaining.size == existing.size) return

        pushUndoSnapshot()
        val currentMap = _viewerState.value.annotationsByPage.toMutableMap()
        if (remaining.isEmpty()) {
            currentMap.remove(pageIndex)
        } else {
            currentMap[pageIndex] = remaining
        }
        _viewerState.update {
            it.copy(
                annotationsByPage = currentMap,
                canUndo = undoStack.isNotEmpty(),
                canRedo = false,
                hasUnsavedChanges = currentMap.values.any { list -> list.isNotEmpty() }
            )
        }
    }

    private fun isPointNearAnnotation(pt: NormPoint, ann: PdfAnnotation): Boolean {
        return when (ann) {
            is PdfAnnotation.MarkupAnnotation -> ann.rects.any { it.contains(pt.x, pt.y, 0.02f) }
            is PdfAnnotation.StrokeAnnotation -> ann.points.any { p ->
                kotlin.math.hypot((p.x - pt.x).toDouble(), (p.y - pt.y).toDouble()) < 0.03
            }
            is PdfAnnotation.TextAnnotation -> {
                val box = NormRect(ann.x - 0.02f, ann.y - 0.03f, ann.x + 0.25f, ann.y + 0.05f)
                box.contains(pt.x, pt.y, 0.02f)
            }
            is PdfAnnotation.SignatureAnnotation -> ann.rect.contains(pt.x, pt.y, 0.02f)
        }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(cloneAnnotations(_viewerState.value.annotationsByPage))
        val prev = undoStack.removeLast()
        _viewerState.update {
            it.copy(
                annotationsByPage = prev,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                hasUnsavedChanges = prev.values.any { list -> list.isNotEmpty() }
            )
        }
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(cloneAnnotations(_viewerState.value.annotationsByPage))
        val next = redoStack.removeLast()
        _viewerState.update {
            it.copy(
                annotationsByPage = next,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                hasUnsavedChanges = next.values.any { list -> list.isNotEmpty() }
            )
        }
    }

    private fun pushUndoSnapshot() {
        undoStack.addLast(cloneAnnotations(_viewerState.value.annotationsByPage))
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun cloneAnnotations(map: Map<Int, List<PdfAnnotation>>): Map<Int, List<PdfAnnotation>> {
        return map.mapValues { it.value.toList() }
    }

    private fun resetEditingState() {
        undoStack.clear()
        redoStack.clear()
        _viewerState.update {
            it.copy(
                annotationsByPage = emptyMap(),
                canUndo = false,
                canRedo = false,
                hasUnsavedChanges = false
            )
        }
    }

    fun saveAnnotationsAsCopy(destUri: Uri) {
        val src = engine.getWorkingFile() ?: return
        val annotations = _viewerState.value.annotationsByPage
        val pwd = engine.getActivePassword()
        viewModelScope.launch {
            _viewerState.update { it.copy(isBusySaving = true) }
            runCatching {
                val tempOut = withContext(Dispatchers.IO) {
                    File(getApplication<Application>().cacheDir, "working_pdf/annotated_copy.pdf").apply {
                        parentFile?.mkdirs()
                    }
                }
                withContext(Dispatchers.IO) {
                    FileOutputStream(tempOut).use { fos ->
                        PdfAnnotationSaver.saveAnnotatedPdf(
                            sourceFile = src,
                            password = pwd,
                            annotationsByPage = annotations,
                            outputStream = fos
                        )
                    }
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                        tempOut.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Tidak bisa menulis ke file tujuan")
                }
            }.onSuccess {
                _viewerState.update {
                    it.copy(
                        isBusySaving = false,
                        statusMessage = "Salinan PDF berhasil disimpan"
                    )
                }
            }.onFailure { err ->
                _viewerState.update {
                    it.copy(
                        isBusySaving = false,
                        statusMessage = "Gagal menyimpan: ${err.message}"
                    )
                }
            }
        }
    }

    fun overwriteOriginalWithAnnotations() {
        val uri = currentUri
        val src = engine.getWorkingFile() ?: return
        if (uri == null) {
            _viewerState.update { it.copy(statusMessage = "URI file asli tidak tersedia, gunakan Simpan Salinan") }
            return
        }
        val annotations = _viewerState.value.annotationsByPage
        val pwd = engine.getActivePassword()
        viewModelScope.launch {
            _viewerState.update { it.copy(isBusySaving = true) }
            runCatching {
                val tempOut = withContext(Dispatchers.IO) {
                    File(getApplication<Application>().cacheDir, "working_pdf/overwrite_tmp.pdf").apply {
                        parentFile?.mkdirs()
                    }
                }
                withContext(Dispatchers.IO) {
                    FileOutputStream(tempOut).use { fos ->
                        PdfAnnotationSaver.saveAnnotatedPdf(
                            sourceFile = src,
                            password = pwd,
                            annotationsByPage = annotations,
                            outputStream = fos
                        )
                    }
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        tempOut.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Penyedia file tidak mengizinkan penimpaan langsung")
                }
                val currentPage = _viewerState.value.currentPage
                engine.openFromFile(tempOut, null)
                resetEditingState()
                val ver = ++docVersionCounter
                _docState.value = DocumentUiState.Loaded(
                    uri = uri,
                    displayName = currentDisplayName,
                    pageCount = engine.pageCount,
                    initialPage = currentPage.coerceIn(0, (engine.pageCount - 1).coerceAtLeast(0)),
                    docVersion = ver
                )
            }.onSuccess {
                _viewerState.update {
                    it.copy(
                        isBusySaving = false,
                        statusMessage = "File asli berhasil diperbarui"
                    )
                }
            }.onFailure { err ->
                _viewerState.update {
                    it.copy(
                        isBusySaving = false,
                        statusMessage = "Tidak dapat menimpa file asli (${err.message}). Gunakan 'Simpan sebagai Salinan'."
                    )
                }
            }
        }
    }

    fun applyPageEdits(pageSpecs: List<PageSpec>, destUri: Uri?, overwriteOriginal: Boolean) {
        val src = engine.getWorkingFile() ?: return
        val pwd = engine.getActivePassword()
        val hasUnsaved = _viewerState.value.hasUnsavedChanges
        val annotations = _viewerState.value.annotationsByPage
        viewModelScope.launch {
            _viewerState.update { it.copy(isBusySaving = true) }
            runCatching {
                val effectiveSource: File
                val effectivePwd: String?
                if (hasUnsaved) {
                    val bakedFile = withContext(Dispatchers.IO) {
                        File(getApplication<Application>().cacheDir, "working_pdf/baked_before_page_op.pdf").apply {
                            parentFile?.mkdirs()
                        }
                    }
                    withContext(Dispatchers.IO) {
                        FileOutputStream(bakedFile).use { fos ->
                            PdfAnnotationSaver.saveAnnotatedPdf(src, pwd, annotations, fos)
                        }
                    }
                    effectiveSource = bakedFile
                    effectivePwd = null
                } else {
                    effectiveSource = src
                    effectivePwd = pwd
                }

                val tempOut = withContext(Dispatchers.IO) {
                    File(getApplication<Application>().cacheDir, "working_pdf/page_edited.pdf").apply {
                        parentFile?.mkdirs()
                    }
                }
                withContext(Dispatchers.IO) {
                    FileOutputStream(tempOut).use { fos ->
                        PdfPageManager.applyPageOperations(
                            sourceFile = effectiveSource,
                            password = effectivePwd,
                            pageSpecs = pageSpecs,
                            outputStream = fos
                        )
                    }

                    if (destUri != null) {
                        getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                            tempOut.inputStream().use { input -> input.copyTo(out) }
                        } ?: throw IllegalStateException("Gagal menulis file salinan")
                    } else if (overwriteOriginal && currentUri != null) {
                        getApplication<Application>().contentResolver.openOutputStream(currentUri!!, "wt")?.use { out ->
                            tempOut.inputStream().use { input -> input.copyTo(out) }
                        } ?: throw IllegalStateException("Penyedia file hanya mengizinkan baca-saja")
                    }
                }

                if (destUri != null) {
                    currentUri = destUri
                    currentDisplayName = withContext(Dispatchers.IO) { engine.resolveDisplayName(destUri) }
                }

                engine.openFromFile(tempOut, null)
                wordBoxCache.clear()
                resetEditingState()
                val count = engine.pageCount
                currentUri?.let { uri ->
                    recentRepo.upsertRecentFile(
                        RecentFile(
                            uriString = uri.toString(),
                            displayName = currentDisplayName,
                            lastPage = 0,
                            pageCount = count,
                            lastOpenedAt = System.currentTimeMillis()
                        )
                    )
                    refreshRecentFiles()
                }
                val ver = ++docVersionCounter
                _viewerState.update { it.copy(currentPage = 0) }
                _docState.value = DocumentUiState.Loaded(
                    uri = currentUri,
                    displayName = currentDisplayName,
                    pageCount = count,
                    initialPage = 0,
                    docVersion = ver
                )
            }.onSuccess {
                _viewerState.update {
                    it.copy(
                        isBusySaving = false,
                        statusMessage = if (destUri != null) "Halaman berhasil disimpan sebagai salinan" else "Perubahan halaman diterapkan"
                    )
                }
            }.onFailure { err ->
                _viewerState.update {
                    it.copy(
                        isBusySaving = false,
                        statusMessage = "Gagal memproses halaman: ${err.message}"
                    )
                }
            }
        }
    }

    fun extractPagesToUri(pageIndices: List<Int>, destUri: Uri) {
        val src = engine.getWorkingFile() ?: return
        val pwd = engine.getActivePassword()
        val hasUnsaved = _viewerState.value.hasUnsavedChanges
        val annotations = _viewerState.value.annotationsByPage
        val specs = pageIndices.map { PageSpec(originalIndex = it, extraRotationDegrees = 0) }
        viewModelScope.launch {
            _viewerState.update { it.copy(isBusySaving = true) }
            runCatching {
                val effectiveSource: File
                val effectivePwd: String?
                if (hasUnsaved) {
                    val bakedFile = withContext(Dispatchers.IO) {
                        File(getApplication<Application>().cacheDir, "working_pdf/baked_before_extract.pdf").apply {
                            parentFile?.mkdirs()
                        }
                    }
                    withContext(Dispatchers.IO) {
                        FileOutputStream(bakedFile).use { fos ->
                            PdfAnnotationSaver.saveAnnotatedPdf(src, pwd, annotations, fos)
                        }
                    }
                    effectiveSource = bakedFile
                    effectivePwd = null
                } else {
                    effectiveSource = src
                    effectivePwd = pwd
                }

                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                        PdfPageManager.applyPageOperations(effectiveSource, effectivePwd, specs, out)
                    } ?: throw IllegalStateException("Gagal membuka file tujuan")
                }
            }.onSuccess {
                _viewerState.update {
                    it.copy(isBusySaving = false, statusMessage = "Ekstrak ${specs.size} halaman berhasil disimpan")
                }
            }.onFailure { err ->
                _viewerState.update {
                    it.copy(isBusySaving = false, statusMessage = "Gagal mengekstrak: ${err.message}")
                }
            }
        }
    }

    fun mergeExternalPdfs(uris: List<Uri>, destUri: Uri) {
        viewModelScope.launch {
            _viewerState.update { it.copy(isBusySaving = true) }
            runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                        PdfPageManager.mergePdfs(getApplication(), uris, out)
                    } ?: throw IllegalStateException("Gagal membuat file tujuan")
                }
            }.onSuccess {
                _viewerState.update {
                    it.copy(isBusySaving = false, statusMessage = "Berhasil menggabungkan ${uris.size} PDF")
                }
            }.onFailure { err ->
                val msg = if (err is InvalidPasswordException) {
                    "Salah satu file PDF terkunci password. Buka PDF terlebih dahulu sebelum menggabungkan."
                } else {
                    "Gagal menggabungkan PDF: ${err.message}"
                }
                _viewerState.update {
                    it.copy(isBusySaving = false, statusMessage = msg)
                }
            }
        }
    }

    fun splitExternalPdf(sourceUri: Uri, rangeSpec: String, destUri: Uri) {
        viewModelScope.launch {
            _viewerState.update { it.copy(isBusySaving = true) }
            runCatching {
                val tempSrc = withContext(Dispatchers.IO) {
                    File(getApplication<Application>().cacheDir, "working_pdf/split_src.pdf").apply {
                        parentFile?.mkdirs()
                    }
                }
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(sourceUri)?.use { input ->
                        FileOutputStream(tempSrc).use { out -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Gagal membaca file sumber")
                }
                val totalPages = withContext(Dispatchers.IO) {
                    com.tom_roush.pdfbox.pdmodel.PDDocument.load(tempSrc).use { it.numberOfPages }
                }
                val indices = PdfPageManager.parsePageRanges(rangeSpec, totalPages)
                require(indices.isNotEmpty()) { "Rentang halaman tidak valid (total $totalPages halaman)" }
                val specs = indices.map { PageSpec(it, 0) }
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(destUri)?.use { out ->
                        PdfPageManager.applyPageOperations(tempSrc, null, specs, out)
                    } ?: throw IllegalStateException("Gagal menulis file hasil")
                }
            }.onSuccess {
                _viewerState.update {
                    it.copy(isBusySaving = false, statusMessage = "PDF berhasil dipisah/diekstrak")
                }
            }.onFailure { err ->
                val msg = if (err is InvalidPasswordException) {
                    "File PDF terkunci password. Buka PDF terlebih dahulu sebelum memisah."
                } else {
                    "Gagal memisah PDF: ${err.message}"
                }
                _viewerState.update {
                    it.copy(isBusySaving = false, statusMessage = msg)
                }
            }
        }
    }

    fun shareCurrentPdf(activityContext: Context) {
        val file = engine.getWorkingFile() ?: return
        val hasUnsaved = _viewerState.value.hasUnsavedChanges
        val annotations = _viewerState.value.annotationsByPage
        val pwd = engine.getActivePassword()
        val rawName = currentDisplayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val safeName = if (rawName.lowercase().endsWith(".pdf")) rawName else "$rawName.pdf"
        viewModelScope.launch {
            runCatching {
                val shareFile = withContext(Dispatchers.IO) {
                    val dir = File(activityContext.cacheDir, "shared_pdf").apply { mkdirs() }
                    val target = File(dir, safeName)
                    if (hasUnsaved) {
                        FileOutputStream(target).use { fos ->
                            PdfAnnotationSaver.saveAnnotatedPdf(
                                sourceFile = file,
                                password = pwd,
                                annotationsByPage = annotations,
                                outputStream = fos
                            )
                        }
                    } else {
                        file.copyTo(target, overwrite = true)
                    }
                    target
                }
                val contentUri = FileProvider.getUriForFile(
                    activityContext,
                    "${activityContext.packageName}.fileprovider",
                    shareFile
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/pdf"
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                activityContext.startActivity(Intent.createChooser(shareIntent, "Bagikan PDF"))
            }.onFailure { err ->
                _viewerState.update { it.copy(statusMessage = "Gagal membagikan: ${err.message}") }
            }
        }
    }

    fun printCurrentPdf(activityContext: Context) {
        val file = engine.getWorkingFile() ?: return
        val hasUnsaved = _viewerState.value.hasUnsavedChanges
        val annotations = _viewerState.value.annotationsByPage
        val pwd = engine.getActivePassword()
        viewModelScope.launch {
            runCatching {
                val printFile = withContext(Dispatchers.IO) {
                    if (hasUnsaved) {
                        File(activityContext.cacheDir, "working_pdf/print_annotated.pdf").also { outFile ->
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                PdfAnnotationSaver.saveAnnotatedPdf(
                                    sourceFile = file,
                                    password = pwd,
                                    annotationsByPage = annotations,
                                    outputStream = fos
                                )
                            }
                        }
                    } else {
                        file
                    }
                }
                val printManager = activityContext.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val adapter = PdfPrintAdapter(printFile, currentDisplayName, engine.pageCount)
                printManager.print(currentDisplayName, adapter, PrintAttributes.Builder().build())
            }.onFailure { err ->
                _viewerState.update { it.copy(statusMessage = "Gagal mencetak: ${err.message}") }
            }
        }
    }

    fun clearStatusMessage() {
        _viewerState.update { it.copy(statusMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        engine.close()
    }
}

