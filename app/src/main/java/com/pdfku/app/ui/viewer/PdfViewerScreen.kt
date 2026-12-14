package com.pdfku.app.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.pdfku.app.model.EditTool
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.NormRect
import com.pdfku.app.model.PdfAnnotation
import com.pdfku.app.model.ReadingMode
import com.pdfku.app.model.SavedSignature
import com.pdfku.app.model.TextBox
import com.pdfku.app.pdf.CachedPdfBitmap
import com.pdfku.app.viewmodel.ViewerControlState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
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
    getCachedPage: (Int, Int) -> CachedPdfBitmap?,
    getAnyCachedForPage: (Int) -> CachedPdfBitmap?,
    renderPage: suspend (Int, Int) -> CachedPdfBitmap?,
    prefetchPage: suspend (Int, Int) -> Unit,
    renderPageRegion: suspend (Int, NormRect, Int, Int) -> CachedPdfBitmap?,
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
    onUpdateAnnotation: (PdfAnnotation) -> Unit,
    onDeleteAnnotation: (Int, String) -> Unit,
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
    val view = LocalView.current

    var isFullScreen by rememberSaveable { mutableStateOf(false) }
    var showOverflow by remember { mutableStateOf(false) }
    var showOutlineSheet by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var pendingTextTarget by remember { mutableStateOf<Pair<Int, NormPoint>?>(null) }
    var editingTextAnnotation by remember { mutableStateOf<PdfAnnotation.TextAnnotation?>(null) }

    LaunchedEffect(viewerState.isEditMode, viewerState.isSearchOpen) {
        if (viewerState.isEditMode || viewerState.isSearchOpen) {
            isFullScreen = false
        }
    }

    LaunchedEffect(isFullScreen) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFullScreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val window = view.context.findActivity()?.window ?: return@onDispose
            WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
        }
    }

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

        LaunchedEffect(viewerState.searchScrollTrigger) {
            val trigger = viewerState.searchScrollTrigger
            if (trigger != null) {
                listState.animateScrollToItem(trigger.second)
            }
        }

        // Deferred zoom & pan states (panX read only in graphicsLayer Draw phase + snapshotFlow)
        val zoomScaleState = remember { mutableFloatStateOf(1f) }
        val panXState = remember { mutableFloatStateOf(0f) }
        val isZoomed by remember { derivedStateOf { zoomScaleState.floatValue > 1.01f } }
        val showZoomResetPill by remember { derivedStateOf { zoomScaleState.floatValue > 1.05f } }

        var flingJob by remember { mutableStateOf<Job?>(null) }
        var isScrubbing by remember { mutableStateOf(false) }
        var scrubPage by remember { mutableIntStateOf(0) }

        val activeMatch = viewerState.searchMatches.getOrNull(viewerState.currentMatchIndex)

        Scaffold(
            topBar = {
                AnimatedVisibility(visible = !isFullScreen) {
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
                                if (!viewerState.isEditMode && !viewerState.isSearchOpen) {
                                    IconButton(onClick = { isFullScreen = true }) {
                                        Icon(Icons.Default.Fullscreen, contentDescription = "Layar penuh")
                                    }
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
                    .then(if (isFullScreen) Modifier else Modifier.padding(padding))
                    .background(bgColor)
            ) {
                val density = LocalDensity.current
                val viewportW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val viewportH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val isDrawingActive = viewerState.isEditMode && viewerState.activeTool != EditTool.NONE
                val horizPadDp = if (isFullScreen) 0.dp else 8.dp
                val horizPadPx = with(density) { (horizPadDp * 2).toPx() }
                val basePageWidthPx = (viewportW - horizPadPx).coerceAtLeast(100f)
                val basePageWidthDp = with(density) { basePageWidthPx.toDp() }

                // Background neighbor page prefetching for zero-spinner scrolling
                LaunchedEffect(visiblePage, docVersion, basePageWidthPx) {
                    delay(100)
                    val baseRenderWidth = ((basePageWidthPx * 1.75f / 50f).roundToInt() * 50)
                        .coerceIn(1000, 2400)
                    for (offset in listOf(1, -1, 2, -2, 3)) {
                        val target = visiblePage + offset
                        if (target in 0 until pageCount) {
                            prefetchPage(target, baseRenderWidth)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(isDrawingActive, viewerState.isEditMode, viewerState.isSearchOpen) {
                            if (isDrawingActive) return@pointerInput
                            detectTapGestures(
                                onTap = {
                                    if (!viewerState.isEditMode && !viewerState.isSearchOpen) {
                                        isFullScreen = !isFullScreen
                                    }
                                },
                                onDoubleTap = { tapOffset ->
                                    flingJob?.cancel()
                                    val oldScale = zoomScaleState.floatValue
                                    val oldPanX = panXState.floatValue
                                    val targetScale = when {
                                        oldScale < 1.5f -> 2.5f
                                        oldScale < 4.5f -> 6f
                                        else -> 1f
                                    }
                                    if (targetScale <= 1.01f) {
                                        zoomScaleState.floatValue = 1f
                                        panXState.floatValue = 0f
                                    } else {
                                        val maxPanX = (viewportW * (targetScale - 1f)) / 2f
                                        val scaleRatio = targetScale / oldScale
                                        val targetPanX = (tapOffset.x - viewportW / 2f -
                                            (tapOffset.x - viewportW / 2f - oldPanX) * scaleRatio)
                                            .coerceIn(-maxPanX, maxPanX)
                                        val scrollCorrection = (listState.firstVisibleItemScrollOffset + tapOffset.y) *
                                            (scaleRatio - 1f)
                                        zoomScaleState.floatValue = targetScale
                                        panXState.floatValue = targetPanX
                                        listState.dispatchRawDelta(scrollCorrection)
                                    }
                                }
                            )
                        }
                        .pointerInput(isDrawingActive, viewportW, viewportH) {
                            if (isDrawingActive) return@pointerInput
                            val touchSlop = viewConfiguration.touchSlop
                            awaitEachGesture {
                                val firstDown = awaitFirstDown(requireUnconsumed = false)
                                flingJob?.cancel()
                                val velocityTracker = VelocityTracker()
                                velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)
                                var hadMultiTouch = false
                                var totalPan = 0f
                                var gestureConsuming = false

                                do {
                                    val event = awaitPointerEvent()
                                    val pressedChanges = event.changes.filter { it.pressed }
                                    val pointerCount = pressedChanges.size
                                    if (pointerCount >= 2) hadMultiTouch = true

                                    if (pointerCount == 1 && !hadMultiTouch) {
                                        val single = pressedChanges.first()
                                        velocityTracker.addPosition(single.uptimeMillis, single.position)
                                    }

                                    val currentScale = zoomScaleState.floatValue
                                    if (pointerCount >= 2 || currentScale > 1.01f) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        totalPan += panChange.getDistance()

                                        if (pointerCount >= 2 || (currentScale > 1.01f && totalPan > touchSlop)) {
                                            gestureConsuming = true
                                        }

                                        if (gestureConsuming) {
                                            val newScale = (currentScale * zoomChange).coerceIn(1f, 20f)
                                            val maxPanX = (viewportW * (newScale - 1f)) / 2f

                                            zoomScaleState.floatValue = newScale
                                            panXState.floatValue = if (newScale <= 1.01f) {
                                                0f
                                            } else {
                                                (panXState.floatValue + panChange.x).coerceIn(-maxPanX, maxPanX)
                                            }

                                            if (newScale != currentScale) {
                                                val centroid = event.calculateCentroid(useCurrent = false)
                                                val anchorY = if (centroid.isSpecified) centroid.y else viewportH / 2f
                                                val scrollCorrection = (listState.firstVisibleItemScrollOffset + anchorY) *
                                                    (newScale / currentScale - 1f)
                                                listState.dispatchRawDelta(scrollCorrection)
                                            }

                                            if (newScale > 1.01f && panChange != Offset.Zero) {
                                                listState.dispatchRawDelta(-panChange.y)
                                            }

                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })

                                if (gestureConsuming && zoomScaleState.floatValue > 1.01f && !hadMultiTouch) {
                                    val velocity = velocityTracker.calculateVelocity()
                                    val vx = velocity.x
                                    val vy = velocity.y
                                    if (kotlin.math.abs(vx) > 100f || kotlin.math.abs(vy) > 100f) {
                                        flingJob = scope.launch {
                                            val decay = exponentialDecay<Float>(frictionMultiplier = 1.4f)
                                            launch {
                                                val animX = Animatable(panXState.floatValue)
                                                val maxPanX = (viewportW * (zoomScaleState.floatValue - 1f)) / 2f
                                                animX.animateDecay(vx, decay) {
                                                    panXState.floatValue = value.coerceIn(-maxPanX, maxPanX)
                                                }
                                            }
                                            launch {
                                                val animY = Animatable(0f)
                                                var lastY = 0f
                                                animY.animateDecay(vy, decay) {
                                                    val delta = value - lastY
                                                    lastY = value
                                                    listState.dispatchRawDelta(-delta)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        userScrollEnabled = !isDrawingActive && !isZoomed,
                        contentPadding = PaddingValues(
                            vertical = if (isFullScreen) 4.dp else 12.dp,
                            horizontal = horizPadDp
                        ),
                        verticalArrangement = Arrangement.spacedBy(if (isFullScreen) 8.dp else 12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(pageCount) { pageIndex ->
                            val currentScale = zoomScaleState.floatValue
                            val ratio = getPageAspectRatio(pageIndex).coerceIn(0.25f, 4f)
                            val pageWidthDp = basePageWidthDp * currentScale
                            val pageHeightDp = (basePageWidthDp * ratio) * currentScale
                            val pageMatches = viewerState.searchMatches.filter { it.pageIndex == pageIndex }
                            val pageAnnotations = viewerState.annotationsByPage[pageIndex].orEmpty()

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(pageHeightDp)
                                    .clipToBounds(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Surface(
                                    tonalElevation = 2.dp,
                                    shadowElevation = 3.dp,
                                    modifier = Modifier
                                        .requiredWidth(pageWidthDp)
                                        .requiredHeight(pageHeightDp)
                                        .graphicsLayer {
                                            translationX = panXState.floatValue
                                        }
                                ) {
                                    PdfPageCanvas(
                                        pageIndex = pageIndex,
                                        docVersion = docVersion,
                                        aspectRatio = ratio,
                                        basePageWidthPx = basePageWidthPx,
                                        viewportW = viewportW,
                                        viewportH = viewportH,
                                        listState = listState,
                                        zoomScaleState = zoomScaleState,
                                        panXState = panXState,
                                        readingMode = viewerState.readingMode,
                                        searchMatches = pageMatches,
                                        activeSearchMatch = activeMatch?.takeIf { it.pageIndex == pageIndex },
                                        annotations = pageAnnotations,
                                        isEditMode = viewerState.isEditMode,
                                        activeTool = viewerState.activeTool,
                                        selectedColorArgb = viewerState.selectedColorArgb,
                                        strokeWidthNorm = viewerState.strokeWidthNorm,
                                        selectedSignature = viewerState.selectedSignature,
                                        getCachedPage = getCachedPage,
                                        getAnyCachedForPage = getAnyCachedForPage,
                                        renderPage = renderPage,
                                        renderPageRegion = renderPageRegion,
                                        loadWordBoxes = loadWordBoxes,
                                        onAddAnnotation = onAddAnnotation,
                                        onUpdateAnnotation = onUpdateAnnotation,
                                        onEraseNear = { pt -> onEraseNear(pageIndex, pt) },
                                        onRequestTextAt = { pt -> pendingTextTarget = pageIndex to pt },
                                        onRequestEditText = { textAnn -> editingTextAnnotation = textAnn },
                                        onRequestSignaturePicker = { showSignatureDialog = true }
                                    )
                                }
                            }
                        }
                    }
                }

                // Subtle exit-fullscreen pill
                AnimatedVisibility(
                    visible = isFullScreen,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { isFullScreen = false }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FullscreenExit,
                                contentDescription = "Keluar layar penuh"
                            )
                        }
                    }
                }

                // Floating page indicator & zoom reset pills
                if (pageCount > 0 && (!isFullScreen || isScrubbing || showZoomResetPill)) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isFullScreen || isScrubbing) {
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
                        }
                        if (showZoomResetPill) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable {
                                        flingJob?.cancel()
                                        zoomScaleState.floatValue = 1f
                                        panXState.floatValue = 0f
                                    }
                            ) {
                                Text(
                                    text = "${String.format(Locale.US, "%.1f", zoomScaleState.floatValue)}x • Reset",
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
                                .offset {
                                    IntOffset(
                                        with(density) { (-44).dp.roundToPx() },
                                        thumbOffsetY + with(density) { 20.dp.roundToPx() }
                                    )
                                }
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

        editingTextAnnotation?.let { existing ->
            AddTextAnnotationDialog(
                initialText = existing.text,
                initialFontSize = existing.fontSizeSp,
                isEditing = true,
                onDelete = {
                    onDeleteAnnotation(existing.pageIndex, existing.id)
                    editingTextAnnotation = null
                },
                onDismiss = { editingTextAnnotation = null },
                onConfirm = { text, fontSize ->
                    onUpdateAnnotation(existing.copy(text = text, fontSizeSp = fontSize))
                    editingTextAnnotation = null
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

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
