package com.pdfku.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pdfku.app.pdf.PageSpec
import com.pdfku.app.ui.home.HomeScreen
import com.pdfku.app.ui.home.MergePdfDialog
import com.pdfku.app.ui.home.SplitPdfDialog
import com.pdfku.app.ui.pagemanager.PageManagerScreen
import com.pdfku.app.ui.theme.PdfKuTheme
import com.pdfku.app.ui.viewer.PasswordPromptDialog
import com.pdfku.app.ui.viewer.PdfViewerScreen
import com.pdfku.app.viewmodel.DocumentUiState
import com.pdfku.app.viewmodel.PdfViewerViewModel

private enum class ActiveScreen {
    HOME,
    VIEWER,
    PAGE_MANAGER
}

class MainActivity : ComponentActivity() {

    private val viewModel: PdfViewerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val themeMode by viewModel.themeMode.collectAsState()
            val recentFiles by viewModel.recentFiles.collectAsState()
            val docState by viewModel.docState.collectAsState()
            val viewerState by viewModel.viewerState.collectAsState()
            val savedSignatures by viewModel.savedSignatures.collectAsState()
            val context = LocalContext.current

            var activeScreen by rememberSaveable { mutableStateOf(ActiveScreen.HOME) }
            var showDiscardDialog by remember { mutableStateOf(false) }
            var showMergeDialog by remember { mutableStateOf(false) }
            var mergeSelectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
            var showSplitDialog by remember { mutableStateOf(false) }
            var splitSourceUri by remember { mutableStateOf<Uri?>(null) }
            var splitRangeSpec by remember { mutableStateOf("1-3") }
            var pendingPageSpecs by remember { mutableStateOf<List<PageSpec>>(emptyList()) }
            var pendingExtractIndices by remember { mutableStateOf<List<Int>>(emptyList()) }

            LaunchedEffect(docState) {
                when (docState) {
                    is DocumentUiState.Loaded,
                    is DocumentUiState.Loading,
                    is DocumentUiState.PasswordRequired,
                    is DocumentUiState.Error -> {
                        if (activeScreen == ActiveScreen.HOME) {
                            activeScreen = ActiveScreen.VIEWER
                        }
                    }
                    is DocumentUiState.Idle -> {
                        activeScreen = ActiveScreen.HOME
                    }
                }
            }

            LaunchedEffect(viewerState.statusMessage) {
                viewerState.statusMessage?.let { msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    viewModel.clearStatusMessage()
                }
            }

            val openPdfLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    viewModel.openDocument(uri)
                }
            }

            val mergePickLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isNotEmpty()) {
                    mergeSelectedUris = (mergeSelectedUris + uris).distinct()
                }
            }

            val mergeSaveLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/pdf")
            ) { destUri ->
                if (destUri != null && mergeSelectedUris.size >= 2) {
                    viewModel.mergeExternalPdfs(mergeSelectedUris, destUri)
                    showMergeDialog = false
                    mergeSelectedUris = emptyList()
                }
            }

            val splitPickLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    splitSourceUri = uri
                }
            }

            val splitSaveLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/pdf")
            ) { destUri ->
                val src = splitSourceUri
                if (destUri != null && src != null) {
                    viewModel.splitExternalPdf(src, splitRangeSpec, destUri)
                    showSplitDialog = false
                }
            }

            val saveAnnotatedCopyLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/pdf")
            ) { destUri ->
                if (destUri != null) {
                    viewModel.saveAnnotationsAsCopy(destUri)
                }
            }

            val savePageEditCopyLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/pdf")
            ) { destUri ->
                if (destUri != null && pendingPageSpecs.isNotEmpty()) {
                    viewModel.applyPageEdits(pendingPageSpecs, destUri, overwriteOriginal = false)
                    pendingPageSpecs = emptyList()
                    activeScreen = ActiveScreen.VIEWER
                }
            }

            val extractPagesLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/pdf")
            ) { destUri ->
                if (destUri != null && pendingExtractIndices.isNotEmpty()) {
                    viewModel.extractPagesToUri(pendingExtractIndices, destUri)
                    pendingExtractIndices = emptyList()
                }
            }

            fun attemptCloseViewer() {
                if (viewerState.hasUnsavedChanges) {
                    showDiscardDialog = true
                } else {
                    viewModel.closeDocument()
                    activeScreen = ActiveScreen.HOME
                }
            }

            BackHandler(enabled = activeScreen != ActiveScreen.HOME) {
                when (activeScreen) {
                    ActiveScreen.PAGE_MANAGER -> activeScreen = ActiveScreen.VIEWER
                    ActiveScreen.VIEWER -> attemptCloseViewer()
                    ActiveScreen.HOME -> Unit
                }
            }

            PdfKuTheme(themeMode = themeMode) {
                when (activeScreen) {
                    ActiveScreen.HOME -> {
                        HomeScreen(
                            recentFiles = recentFiles,
                            themeMode = themeMode,
                            onCycleTheme = { viewModel.cycleThemeMode() },
                            onOpenPicker = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                            onOpenRecent = { uri -> viewModel.openDocument(uri) },
                            onRemoveRecent = { uriStr -> viewModel.removeRecentFile(uriStr) },
                            onOpenMerge = {
                                mergeSelectedUris = emptyList()
                                showMergeDialog = true
                            },
                            onOpenSplit = {
                                splitSourceUri = null
                                showSplitDialog = true
                            }
                        )
                    }

                    ActiveScreen.VIEWER -> {
                        when (val state = docState) {
                            is DocumentUiState.Idle,
                            is DocumentUiState.Loading -> {
                                Scaffold { pad ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(pad),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            CircularProgressIndicator()
                                            Spacer(modifier = Modifier.height(12.dp))
                                            Text("Membuka dokumen PDF...")
                                        }
                                    }
                                }
                            }

                            is DocumentUiState.PasswordRequired -> {
                                Box(modifier = Modifier.fillMaxSize())
                                PasswordPromptDialog(
                                    wrongPassword = state.wrongPassword,
                                    onDismiss = {
                                        viewModel.closeDocument()
                                        activeScreen = ActiveScreen.HOME
                                    },
                                    onSubmit = { pwd ->
                                        viewModel.openDocument(state.uri, password = pwd)
                                    }
                                )
                            }

                            is DocumentUiState.Error -> {
                                Scaffold { pad ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(pad)
                                            .padding(24.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Text(
                                                text = "Gagal Membuka PDF",
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                            Text(
                                                text = state.message,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Button(onClick = {
                                                viewModel.closeDocument()
                                                activeScreen = ActiveScreen.HOME
                                            }) {
                                                Text("Kembali")
                                            }
                                        }
                                    }
                                }
                            }

                            is DocumentUiState.Loaded -> {
                                PdfViewerScreen(
                                    displayName = state.displayName,
                                    pageCount = state.pageCount,
                                    initialPage = state.initialPage,
                                    docVersion = state.docVersion,
                                    viewerState = viewerState,
                                    savedSignatures = savedSignatures,
                                    getPageAspectRatio = { viewModel.getPageAspectRatio(it) },
                                    getCachedPage = { idx, w -> viewModel.getCachedPage(idx, w) },
                                    getAnyCachedForPage = { idx -> viewModel.getAnyCachedForPage(idx) },
                                    renderPage = { idx, w -> viewModel.renderPage(idx, w) },
                                    prefetchPage = { idx, w -> viewModel.prefetchPage(idx, w) },
                                    renderPageRegion = { idx, crop, w, h ->
                                        viewModel.renderPageRegion(idx, crop, w, h)
                                    },
                                    renderThumbnail = { idx -> viewModel.renderThumbnail(idx) },
                                    loadWordBoxes = { idx -> viewModel.getPageWordBoxes(idx) },
                                    onBack = { attemptCloseViewer() },
                                    onPageChanged = { viewModel.onPageChanged(it) },
                                    onToggleSearch = { viewModel.toggleSearch() },
                                    onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                                    onRunSearch = { viewModel.runSearch() },
                                    onNextMatch = { viewModel.nextSearchMatch() },
                                    onPrevMatch = { viewModel.prevSearchMatch() },
                                    onSetReadingMode = { viewModel.setReadingMode(it) },
                                    onToggleEditMode = { viewModel.toggleEditMode(it) },
                                    onSelectEditTool = { viewModel.selectEditTool(it) },
                                    onSelectColor = { viewModel.selectColor(it) },
                                    onSelectStrokeWidth = { viewModel.selectStrokeWidth(it) },
                                    onSelectSignature = { viewModel.selectSignatureForPlacement(it) },
                                    onSaveSignature = { name, strokes ->
                                        viewModel.saveNewSignature(name, strokes)
                                    },
                                    onDeleteSignature = { viewModel.deleteSavedSignature(it) },
                                    onAddAnnotation = { viewModel.addAnnotation(it) },
                                    onUpdateAnnotation = { viewModel.updateAnnotation(it) },
                                    onDeleteAnnotation = { pageIdx, id ->
                                        viewModel.deleteAnnotationById(pageIdx, id)
                                    },
                                    onEraseNear = { pageIdx, pt -> viewModel.eraseAnnotationsNear(pageIdx, pt) },
                                    onUndo = { viewModel.undo() },
                                    onRedo = { viewModel.redo() },
                                    onSaveAsCopy = {
                                        val base = state.displayName.removeSuffix(".pdf")
                                        saveAnnotatedCopyLauncher.launch("${base}_edit.pdf")
                                    },
                                    onOverwriteOriginal = { viewModel.overwriteOriginalWithAnnotations() },
                                    onOpenPageManager = { activeScreen = ActiveScreen.PAGE_MANAGER },
                                    onShare = { viewModel.shareCurrentPdf(context) },
                                    onPrint = { viewModel.printCurrentPdf(context) }
                                )
                            }
                        }
                    }

                    ActiveScreen.PAGE_MANAGER -> {
                        val loaded = docState as? DocumentUiState.Loaded
                        if (loaded == null) {
                            activeScreen = ActiveScreen.HOME
                        } else {
                            PageManagerScreen(
                                pageCount = loaded.pageCount,
                                docVersion = loaded.docVersion,
                                renderThumbnail = { idx -> viewModel.renderThumbnail(idx) },
                                onBack = { activeScreen = ActiveScreen.VIEWER },
                                onExtractSelected = { indices ->
                                    pendingExtractIndices = indices
                                    val base = loaded.displayName.removeSuffix(".pdf")
                                    extractPagesLauncher.launch("${base}_ekstrak.pdf")
                                },
                                onSaveAsCopy = { specs ->
                                    pendingPageSpecs = specs
                                    val base = loaded.displayName.removeSuffix(".pdf")
                                    savePageEditCopyLauncher.launch("${base}_halaman.pdf")
                                },
                                onOverwriteOriginal = { specs ->
                                    viewModel.applyPageEdits(specs, destUri = null, overwriteOriginal = true)
                                    activeScreen = ActiveScreen.VIEWER
                                }
                            )
                        }
                    }
                }

                if (showDiscardDialog) {
                    AlertDialog(
                        onDismissRequest = { showDiscardDialog = false },
                        title = { Text("Anotasi Belum Disimpan") },
                        text = {
                            Text("Ada perubahan anotasi yang belum disimpan. Yakin ingin keluar dan membuang perubahan?")
                        },
                        confirmButton = {
                            Button(onClick = {
                                showDiscardDialog = false
                                viewModel.closeDocument()
                                activeScreen = ActiveScreen.HOME
                            }) {
                                Text("Keluar")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDiscardDialog = false }) {
                                Text("Batal")
                            }
                        }
                    )
                }

                if (showMergeDialog) {
                    MergePdfDialog(
                        uris = mergeSelectedUris,
                        onPickMore = { mergePickLauncher.launch(arrayOf("application/pdf")) },
                        onMoveUp = { idx ->
                            if (idx > 0) {
                                val mutable = mergeSelectedUris.toMutableList()
                                val item = mutable.removeAt(idx)
                                mutable.add(idx - 1, item)
                                mergeSelectedUris = mutable
                            }
                        },
                        onMoveDown = { idx ->
                            if (idx < mergeSelectedUris.lastIndex) {
                                val mutable = mergeSelectedUris.toMutableList()
                                val item = mutable.removeAt(idx)
                                mutable.add(idx + 1, item)
                                mergeSelectedUris = mutable
                            }
                        },
                        onRemove = { idx ->
                            val mutable = mergeSelectedUris.toMutableList()
                            if (idx in mutable.indices) {
                                mutable.removeAt(idx)
                                mergeSelectedUris = mutable
                            }
                        },
                        onDismiss = { showMergeDialog = false },
                        onConfirmMerge = {
                            mergeSaveLauncher.launch("PDFKu_Gabungan.pdf")
                        }
                    )
                }

                if (showSplitDialog) {
                    SplitPdfDialog(
                        sourceUri = splitSourceUri,
                        onPickSource = { splitPickLauncher.launch(arrayOf("application/pdf")) },
                        onDismiss = { showSplitDialog = false },
                        onConfirmSplit = { _, range ->
                            splitRangeSpec = range
                            splitSaveLauncher.launch("PDFKu_Ekstrak.pdf")
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
        }
        if (uri != null) {
            viewModel.openDocument(uri)
        }
    }
}

