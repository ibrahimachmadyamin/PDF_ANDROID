package com.pdfku.app.ui.pagemanager

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.pdfku.app.pdf.PageSpec
import com.pdfku.app.ui.viewer.SaveOptionsDialog

private data class ManagedPageItem(
    val uid: Int,
    val originalIndex: Int,
    val extraRotation: Int = 0
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageManagerScreen(
    pageCount: Int,
    docVersion: Long,
    renderThumbnail: suspend (Int) -> Bitmap?,
    onBack: () -> Unit,
    onExtractSelected: (List<Int>) -> Unit,
    onSaveAsCopy: (List<PageSpec>) -> Unit,
    onOverwriteOriginal: (List<PageSpec>) -> Unit
) {
    val pages = remember(pageCount) {
        mutableStateListOf<ManagedPageItem>().apply {
            for (i in 0 until pageCount) {
                add(ManagedPageItem(uid = i, originalIndex = i, extraRotation = 0))
            }
        }
    }
    val selectedUids = remember { mutableStateListOf<Int>() }
    var showSaveDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            val allSelected = pages.isNotEmpty() && selectedUids.size == pages.size
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                title = { Text("Kelola Halaman (${pages.size})") },
                actions = {
                    IconButton(
                        enabled = pages.isNotEmpty(),
                        onClick = {
                            if (allSelected) {
                                selectedUids.clear()
                            } else {
                                selectedUids.clear()
                                selectedUids.addAll(pages.map { it.uid })
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (allSelected) Icons.Default.Deselect else Icons.Default.SelectAll,
                            contentDescription = if (allSelected) "Batal pilih semua" else "Pilih semua"
                        )
                    }
                }
            )
        },
        bottomBar = {
            BottomAppBar {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        enabled = selectedUids.isNotEmpty(),
                        onClick = {
                            val selectedIndices = pages
                                .filter { it.uid in selectedUids }
                                .map { it.originalIndex }
                            if (selectedIndices.isNotEmpty()) {
                                onExtractSelected(selectedIndices)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ekstrak (${selectedUids.size})")
                    }

                    Button(
                        enabled = pages.isNotEmpty(),
                        onClick = { showSaveDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Terapkan")
                    }
                }
            }
        }
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(pages, key = { _, item -> item.uid }) { index, item ->
                var thumb by remember(item.originalIndex, docVersion) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(item.originalIndex, docVersion) {
                    thumb = renderThumbnail(item.originalIndex)
                }
                val isSelected = item.uid in selectedUids

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.border(
                        width = if (isSelected) 2.dp else 0.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        shape = RoundedCornerShape(12.dp)
                    )
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.75f)
                                .background(Color.White, RoundedCornerShape(8.dp))
                                .clickable {
                                    if (isSelected) selectedUids.remove(item.uid) else selectedUids.add(item.uid)
                                }
                        ) {
                            thumb?.let { bmp ->
                                val rotScale = if (item.extraRotation % 180 != 0) 0.75f else 1f
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Halaman ${index + 1}",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .graphicsLayer {
                                            rotationZ = item.extraRotation.toFloat()
                                            scaleX = rotScale
                                            scaleY = rotScale
                                        }
                                )
                            }
                            Icon(
                                imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                contentDescription = "Pilih halaman",
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else Color.Gray,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                            )
                            val rotLabel = if (item.extraRotation != 0) " • ${item.extraRotation}°" else ""
                            Text(
                                text = "Hal. ${index + 1} (Asli #${item.originalIndex + 1}$rotLabel)",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                enabled = index > 0,
                                onClick = {
                                    val moved = pages.removeAt(index)
                                    pages.add(index - 1, moved)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Pindah kiri",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    pages[index] = item.copy(extraRotation = (item.extraRotation + 90) % 360)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                    contentDescription = "Putar 90°",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                enabled = pages.size > 1,
                                onClick = {
                                    selectedUids.remove(item.uid)
                                    pages.removeAt(index)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Hapus halaman",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                enabled = index < pages.lastIndex,
                                onClick = {
                                    val moved = pages.removeAt(index)
                                    pages.add(index + 1, moved)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Pindah kanan",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        val specs = pages.map { PageSpec(it.originalIndex, it.extraRotation) }
        SaveOptionsDialog(
            title = "Simpan Perubahan Halaman",
            onDismiss = { showSaveDialog = false },
            onSaveAsCopy = {
                showSaveDialog = false
                onSaveAsCopy(specs)
            },
            onOverwriteOriginal = {
                showSaveDialog = false
                onOverwriteOriginal(specs)
            }
        )
    }
}

