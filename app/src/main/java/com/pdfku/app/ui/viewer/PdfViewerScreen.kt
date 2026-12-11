package com.pdfku.app.ui.viewer

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pages
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pdfku.app.model.EditTool
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.PdfAnnotation
import com.pdfku.app.model.ReadingMode
import com.pdfku.app.model.SavedSignature
import com.pdfku.app.model.TextBox
import com.pdfku.app.viewmodel.ViewerControlState
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    displayName: String,
    pageCount: Int,
    initialPage: Int,
    docVersion: Long,
    viewerState: ViewerControlState,
    savedSignatures: List<SavedSignature>,
    getPageAspectRatio: (Int) -> Float,
    renderPage: suspend (Int, Int) -> Bitmap?,
    renderThumbnail: suspend (Int) -> Bitmap?,
    loadWordBoxes: suspend (Int) -> List<TextBox>,
    onBack: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRunSearch: () -> Unit,
    onNextMatch: () -> Int?,
    onPrevMatch: () -> Int?,
    onSetReadingMode: (ReadingMode) -> Unit,
    onToggleEditMode: (Boolean?) -> Unit,
    onSelectEditTool: (EditTool) -> Unit,
    onSelectColor: (Int) -> Unit,
    onSelectStrokeWidth: (Float) -> Unit,
    onSelectSignature: (SavedSignature) -> Unit,
    onSaveSignature: (String, List<List<NormPoint>>) -> Unit,
    onDeleteSignature: (String) -> Unit,
    onAddAnnotation: (PdfAnnotation) -> Unit,
    onEraseNear: (Int, NormPoint) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSaveAsCopy: () -> Unit,
    onOverwriteOriginal: () -> Unit,
    onOpenPageManager: () -> Unit,
    onShare: () -> Unit,
    onPrint: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var showOverflow by remember { mutableStateOf(false) }
    var showOutlineSheet by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var pendingTextTarget by remember { mutableStateOf<Pair<Int, NormPoint>?>(null) }

    key(docVersion) {
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = initialPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        )

        val visiblePage by remember {
            derivedStateOf {
                val layoutInfo = listState.layoutInfo
                val visible = layoutInfo.visibleItemsInfo
                if (visible.isEmpty()) {
                    listState.firstVisibleItemIndex
                } else {
                    val center = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                    visible.minByOrNull { kotlin.math.abs((it.offset + it.size / 2) - center) }?.index
                        ?: listState.firstVisibleItemIndex
                }
            }
        }

        LaunchedEffect(visiblePage) {
            onPageChanged(visiblePage)
        }

        LaunchedEffect(viewerState.searchMatches) {
            val firstMatch = viewerState.searchMatches.firstOrNull()
            if (firstMatch != null) {
                listState.animateScrollToItem(firstMatch.pageIndex)
            }
        }

        // Pinch-to-zoom & pan state
        var zoomScale by remember { mutableFloatStateOf(1f) }
        var panX by remember { mutableFloatStateOf(0f) }
        var panY by remember { mutableFloatStateOf(0f) }
        var isScrubbing by remember { mutableStateOf(false) }
        var scrubPage by remember { mutableStateOf(0) }

        val activeMatch = viewerState.searchMatches.getOrNull(viewerState.currentMatchIndex)

        Scaffold(
            topBar = {
                Column {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                            }
                        },
                        title = {
                            Text(
                                text = displayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        actions = {
                            IconButton(onClick = onToggleSearch) {
                                Icon(Icons.Default.Search, contentDescription = "Cari teks")
                            }
                            IconButton(onClick = { onToggleEditMode(null) }) {
                                Icon(
                                    imageVector = if (viewerState.isEditMode) Icons.Default.Check else Icons.Default.Edit,
                                    contentDescription = if (viewerState.isEditMode) "Selesai edit" else "Mode edit"
                                )
                            }
                            Box {
                                IconButton(onClick = { showOverflow = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Menu lainnya")
                                }
                                DropdownMenu(
                                    expanded = showOverflow,
                                    onDismissRequest = { showOverflow = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Daftar Isi & Thumbnail") },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Toc, null) },
                                        onClick = {
                                            showOverflow = false
                                            showOutlineSheet = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Kelola Halaman") },
                                        leadingIcon = { Icon(Icons.Default.Pages, null) },
                                        onClick = {
                                            showOverflow = false
                                            onOpenPageManager()
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Mode Baca: Normal") },
                                        trailingIcon = {
                                            if (viewerState.readingMode == ReadingMode.NORMAL) {
                                                Icon(Icons.Default.Check, null)
                                            }
                                        },
                                        onClick = {
                                            onSetReadingMode(ReadingMode.NORMAL)
                                            showOverflow = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Mode Baca: Gelap (Invert)") },
                                        trailingIcon = {
                                            if (viewerState.readingMode == ReadingMode.DARK_INVERT) {
                                                Icon(Icons.Default.Check, null)
                                            }
                                        },
                                        onClick = {
                                            onSetReadingMode(ReadingMode.DARK_INVERT)
                                            showOverflow = false
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Mode Baca: Sepia") },
                                        trailingIcon = {
                                            if (viewerState.readingMode == ReadingMode.SEPIA) {
                                                Icon(Icons.Default.Check, null)
                                            }
                                        },
                                        onClick = {
                                            onSetReadingMode(ReadingMode.SEPIA)
                                            showOverflow = false
                                        }
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Bagikan PDF") },
                                        leadingIcon = { Icon(Icons.Default.Share, null) },
                                        onClick = {
                                            showOverflow = false
                                            onShare()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Cetak PDF") },
                                        leadingIcon = { Icon(Icons.Default.Print, null) },
                                        onClick = {
                                            showOverflow = false
                                            onPrint()
                                        }
                                    )
                                }
                            }
                        }
                    )

                    AnimatedVisibility(visible = viewerState.isSearchOpen) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedTextField(
                                    value = viewerState.searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    placeholder = { Text("Cari kata di PDF...") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { onRunSearch() }),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = onRunSearch) {
                                    Icon(Icons.Default.Search, contentDescription = "Cari")
                                }
                                if (viewerState.searchMatches.isNotEmpty()) {
                                    Text(
                                        text = "${viewerState.currentMatchIndex + 1}/${viewerState.searchMatches.size}",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                    IconButton(onClick = {
                                        onPrevMatch()?.let { targetPage ->
                                            scope.launch { listState.animateScrollToItem(targetPage) }
                                        }
                                    }) {
                                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Sebelumnya")
                                    }
                                    IconButton(onClick = {
                                        onNextMatch()?.let { targetPage ->
                                            scope.launch { listState.animateScrollToItem(targetPage) }
                                        }
                                    }) {
                                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Berikutnya")
                                    }
                                } else if (viewerState.hasSearched && !viewerState.isSearching) {
                                    Text(
                                        text = "0 hasil",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp)
                                    )
                                }
                                IconButton(onClick = onToggleSearch) {
                                    Icon(Icons.Default.Close, contentDescription = "Tutup pencarian")
                                }
                            }
                            if (viewerState.isSearching) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                            }
                        }
                    }

                    if (viewerState.isBusySaving) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            bottomBar = {
                AnimatedVisibility(visible = viewerState.isEditMode) {
                    AnnotationToolbar(
                        activeTool = viewerState.activeTool,
                        selectedColorArgb = viewerState.selectedColorArgb,
                        strokeWidthNorm = viewerState.strokeWidthNorm,
                        canUndo = viewerState.canUndo,
                        canRedo = viewerState.canRedo,
                        hasUnsavedChanges = viewerState.hasUnsavedChanges,
                        onSelectTool = onSelectEditTool,
                        onSelectColor = onSelectColor,
                        onSelectStrokeWidth = onSelectStrokeWidth,
                        onOpenSignaturePicker = { showSignatureDialog = true },
                        onUndo = onUndo,
                        onRedo = onRedo,
                        onSaveClick = { showSaveDialog = true }
                    )
                }
            }
        ) { padding ->
            val bgColor = when (viewerState.readingMode) {
                ReadingMode.DARK_INVERT -> Color(0xFF0E0E0E)
                ReadingMode.SEPIA -> Color(0xFFEFE6D5)
                ReadingMode.NORMAL -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(bgColor)
            ) {
                val viewportW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val viewportH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val isDrawingActive = viewerState.isEditMode && viewerState.activeTool != EditTool.NONE

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(isDrawingActive) {
                            if (isDrawingActive) return@pointerInput
                            detectTapGestures(
                                onDoubleTap = {
                                    if (zoomScale > 1.05f) {
                                        zoomScale = 1f
                                        panX = 0f
                                        panY = 0f
                                    } else {
                                        zoomScale = 2.4f
                                    }
                                }
                            )
                        }
                        .pointerInput(isDrawingActive) {
                            if (isDrawingActive) return@pointerInput
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val pointerCount = event.changes.count { it.pressed }
                                    if (pointerCount >= 2 || zoomScale > 1.01f) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val newScale = (zoomScale * zoomChange).coerceIn(1f, 5f)
                                        val maxPanX = (viewportW * (newScale - 1f)) / 2f
                                        val maxPanY = (viewportH * (newScale - 1f)) / 2f
                                        zoomScale = newScale
                                        if (newScale <= 1.01f) {
                                            panX = 0f
                                            panY = 0f
                                        } else {
                                            panX = (panX + panChange.x).coerceIn(-maxPanX, maxPanX)
                                            panY = (panY + panChange.y).coerceIn(-maxPanY, maxPanY)
                                        }
                                        if (pointerCount >= 2 || (zoomScale > 1.01f && panChange.getDistance() > 2f)) {
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        userScrollEnabled = !isDrawingActive && zoomScale <= 1.05f,
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = zoomScale
                                scaleY = zoomScale
                                translationX = panX
                                translationY = panY
                            }
                    ) {
                        items(pageCount) { pageIndex ->
                            val pageMatches = viewerState.searchMatches.filter { it.pageIndex == pageIndex }
                            val pageAnnotations = viewerState.annotationsByPage[pageIndex].orEmpty()

                            Surface(
                                tonalElevation = 2.dp,
                                shadowElevation = 3.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                PdfPageCanvas(
                                    pageIndex = pageIndex,
                                    docVersion = docVersion,
                                    aspectRatio = getPageAspectRatio(pageIndex),
                                    readingMode = viewerState.readingMode,
                                    searchMatches = pageMatches,
                                    activeSearchMatch = activeMatch?.takeIf { it.pageIndex == pageIndex },
                                    annotations = pageAnnotations,
                                    isEditMode = viewerState.isEditMode,
                                    activeTool = viewerState.activeTool,
                                    selectedColorArgb = viewerState.selectedColorArgb,
                                    strokeWidthNorm = viewerState.strokeWidthNorm,
                                    selectedSignature = viewerState.selectedSignature,
                                    renderPage = renderPage,
                                    loadWordBoxes = loadWordBoxes,
                                    onAddAnnotation = onAddAnnotation,
                                    onEraseNear = { pt -> onEraseNear(pageIndex, pt) },
                                    onRequestTextAt = { pt -> pendingTextTarget = pageIndex to pt },
                                    onRequestSignaturePicker = { showSignatureDialog = true }
                                )
                            }
                        }
                    }
                }

                // Floating page indicator & zoom reset pills
                if (pageCount > 0) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { showJumpDialog = true }
                        ) {
                            Text(
                                text = "Halaman ${viewerState.currentPage + 1} / $pageCount",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        if (zoomScale > 1.05f) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        zoomScale = 1f
                                        panX = 0f
                                        panY = 0f
                                    }
                            ) {
                                Text(
                                    text = "${String.format(java.util.Locale.US, "%.1f", zoomScale)}x • Reset",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                // Right-edge fast vertical page scrubber
                if (pageCount > 1 && !viewerState.isEditMode) {
                    val density = LocalDensity.current
                    val trackHeightPx = (viewportH - with(density) { 48.dp.toPx() }).coerceAtLeast(100f)
                    val fraction = if (isScrubbing) {
                        scrubPage.toFloat() / (pageCount - 1).coerceAtLeast(1)
                    } else {
                        viewerState.currentPage.toFloat() / (pageCount - 1).coerceAtLeast(1)
                    }
                    val thumbOffsetY = (fraction * (trackHeightPx - with(density) { 36.dp.toPx() })).roundToInt()

                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(30.dp)
                            .padding(vertical = 24.dp)
                            .pointerInput(pageCount) {
                                detectVerticalDragGestures(
                                    onDragStart = { offset ->
                                        isScrubbing = true
                                        val frac = (offset.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        val target = (frac * (pageCount - 1)).roundToInt()
                                        scrubPage = target
                                        scope.launch { listState.scrollToItem(target) }
                                    },
                                    onVerticalDrag = { change, _ ->
                                        change.consume()
                                        val frac = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                        val target = (frac * (pageCount - 1)).roundToInt()
                                        scrubPage = target
                                        scope.launch { listState.scrollToItem(target) }
                                    },
                                    onDragEnd = { isScrubbing = false },
                                    onDragCancel = { isScrubbing = false }
                                )
                            }
                    ) {
                        // Thumb pill
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = if (isScrubbing) 0.95f else 0.7f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset { IntOffset(0, thumbOffsetY) }
                                .padding(end = 4.dp)
                                .width(10.dp)
                                .height(36.dp)
                        ) {}
                    }

                    if (isScrubbing) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset { IntOffset(with(density) { (-44).dp.roundToPx() }, thumbOffsetY + with(density) { 20.dp.roundToPx() }) }
                        ) {
                            Text(
                                text = "Hal. ${scrubPage + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        if (showOutlineSheet) {
            OutlineAndThumbnailsSheet(
                pageCount = pageCount,
                currentPage = viewerState.currentPage,
                docVersion = docVersion,
                outline = viewerState.outline,
                renderThumbnail = renderThumbnail,
                onSelectPage = { target ->
                    scope.launch { listState.scrollToItem(target) }
                },
                onDismiss = { showOutlineSheet = false }
            )
        }

        if (showJumpDialog) {
            JumpToPageDialog(
                currentPage = viewerState.currentPage,
                pageCount = pageCount,
                onDismiss = { showJumpDialog = false },
                onJump = { target ->
                    showJumpDialog = false
                    scope.launch { listState.scrollToItem(target) }
                }
            )
        }

        pendingTextTarget?.let { (targetPage, normPt) ->
            AddTextAnnotationDialog(
                onDismiss = { pendingTextTarget = null },
                onConfirm = { text, fontSize ->
                    onAddAnnotation(
                        PdfAnnotation.TextAnnotation(
                            id = UUID.randomUUID().toString(),
                            pageIndex = targetPage,
                            x = normPt.x,
                            y = normPt.y,
                            text = text,
                            colorArgb = viewerState.selectedColorArgb,
                            fontSizeSp = fontSize
                        )
                    )
                    pendingTextTarget = null
                }
            )
        }

        if (showSignatureDialog) {
            SignaturePadDialog(
                savedSignatures = savedSignatures,
                onDismiss = { showSignatureDialog = false },
                onSelectSaved = { sig ->
                    onSelectSignature(sig)
                    showSignatureDialog = false
                },
                onSaveAndUse = { name, strokes ->
                    onSaveSignature(name, strokes)
                    showSignatureDialog = false
                },
                onDeleteSaved = onDeleteSignature
            )
        }

        if (showSaveDialog) {
            SaveOptionsDialog(
                onDismiss = { showSaveDialog = false },
                onSaveAsCopy = {
                    showSaveDialog = false
                    onSaveAsCopy()
                },
                onOverwriteOriginal = {
                    showSaveDialog = false
                    onOverwriteOriginal()
                }
            )
        }
    }
}

