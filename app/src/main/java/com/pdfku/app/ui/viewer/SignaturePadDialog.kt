package com.pdfku.app.ui.viewer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.pdfku.app.model.NormPoint
import com.pdfku.app.model.SavedSignature

@Composable
fun SignaturePadDialog(
    savedSignatures: List<SavedSignature>,
    onDismiss: () -> Unit,
    onSelectSaved: (SavedSignature) -> Unit,
    onSaveAndUse: (name: String, strokes: List<List<NormPoint>>) -> Unit,
    onDeleteSaved: (String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(if (savedSignatures.isEmpty()) 0 else 1) }
    val strokes = remember { mutableStateListOf<List<NormPoint>>() }
    var activeStroke by remember { mutableStateOf<List<NormPoint>>(emptyList()) }
    var sigName by remember { mutableStateOf("Tanda Tangan Saya") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tanda Tangan") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Gambar Baru") }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Tersimpan (${savedSignatures.size})") }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (selectedTab == 0) {
                    OutlinedTextField(
                        value = sigName,
                        onValueChange = { sigName = it },
                        label = { Text("Nama Tanda Tangan") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        activeStroke = listOf(
                                            NormPoint((offset.x / w).coerceIn(0f, 1f), (offset.y / h).coerceIn(0f, 1f))
                                        )
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        activeStroke = activeStroke + NormPoint(
                                            (change.position.x / w).coerceIn(0f, 1f),
                                            (change.position.y / h).coerceIn(0f, 1f)
                                        )
                                    },
                                    onDragEnd = {
                                        if (activeStroke.size >= 2) {
                                            strokes.add(activeStroke)
                                        }
                                        activeStroke = emptyList()
                                    },
                                    onDragCancel = {
                                        activeStroke = emptyList()
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.matchParentSize()) {
                            val all = strokes + listOfNotNull(activeStroke.takeIf { it.size >= 2 })
                            for (st in all) {
                                if (st.size < 2) continue
                                val path = Path().apply {
                                    moveTo(st.first().x * size.width, st.first().y * size.height)
                                    for (i in 1 until st.size) {
                                        lineTo(st[i].x * size.width, st[i].y * size.height)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = Color.Black,
                                    style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }
                        if (strokes.isEmpty() && activeStroke.isEmpty()) {
                            Text(
                                text = "Tanda tangan di sini",
                                color = Color.Gray,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(onClick = { strokes.clear() }) {
                            Text("Bersihkan")
                        }
                    }
                } else {
                    if (savedSignatures.isEmpty()) {
                        Text(
                            text = "Belum ada tanda tangan tersimpan. Buat di tab 'Gambar Baru'.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 240.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(savedSignatures, key = { it.id }) { sig ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                        .clickable { onSelectSaved(sig) }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Canvas(
                                        modifier = Modifier
                                            .width(88.dp)
                                            .height(44.dp)
                                            .background(Color.White, RoundedCornerShape(6.dp))
                                    ) {
                                        for (st in sig.strokes) {
                                            if (st.size < 2) continue
                                            val path = Path().apply {
                                                moveTo(st.first().x * size.width, st.first().y * size.height)
                                                for (i in 1 until st.size) {
                                                    lineTo(st[i].x * size.width, st[i].y * size.height)
                                                }
                                            }
                                            drawPath(
                                                path = path,
                                                color = Color.Black,
                                                style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = sig.name,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    IconButton(onClick = { onDeleteSaved(sig.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Hapus TTD")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selectedTab == 0) {
                Button(
                    enabled = strokes.isNotEmpty(),
                    onClick = { onSaveAndUse(sigName, normalizeSignatureStrokes(strokes.toList())) }
                ) {
                    Text("Simpan & Tempel")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}

private fun normalizeSignatureStrokes(strokes: List<List<NormPoint>>): List<List<NormPoint>> {
    val allPts = strokes.flatten()
    if (allPts.isEmpty()) return strokes
    val minX = allPts.minOf { it.x }
    val maxX = allPts.maxOf { it.x }
    val minY = allPts.minOf { it.y }
    val maxY = allPts.maxOf { it.y }
    val spanX = (maxX - minX).coerceAtLeast(0.02f)
    val spanY = (maxY - minY).coerceAtLeast(0.02f)
    val targetSpan = 0.88f
    val scale = minOf(targetSpan / spanX, targetSpan / spanY)
    val offsetX = 0.5f - ((minX + maxX) / 2f) * scale
    val offsetY = 0.5f - ((minY + maxY) / 2f) * scale
    return strokes.map { stroke ->
        stroke.map { pt ->
            NormPoint(
                x = (pt.x * scale + offsetX).coerceIn(0.04f, 0.96f),
                y = (pt.y * scale + offsetY).coerceIn(0.04f, 0.96f)
            )
        }
    }
}

