package com.pdfku.app.ui.home

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun MergePdfDialog(
    initialUris: List<Uri>,
    onPickMore: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmMerge: (List<Uri>) -> Unit
) {
    val context = LocalContext.current
    val items = remember(initialUris) { mutableStateListOf<Uri>().apply { addAll(initialUris) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gabung Beberapa PDF") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onPickMore,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(" Pilih File PDF")
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (items.isEmpty()) {
                    Text(
                        text = "Pilih minimal 2 file PDF untuk digabungkan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(items) { index, uri ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${index + 1}. ${resolveFileName(context, uri)}",
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                IconButton(
                                    enabled = index > 0,
                                    onClick = {
                                        val item = items.removeAt(index)
                                        items.add(index - 1, item)
                                    }
                                ) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = "Naik")
                                }
                                IconButton(
                                    enabled = index < items.lastIndex,
                                    onClick = {
                                        val item = items.removeAt(index)
                                        items.add(index + 1, item)
                                    }
                                ) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = "Turun")
                                }
                                IconButton(onClick = { items.removeAt(index) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Hapus")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = items.size >= 2,
                onClick = { onConfirmMerge(items.toList()) }
            ) {
                Text("Gabung & Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
fun SplitPdfDialog(
    sourceUri: Uri?,
    onPickSource: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmSplit: (Uri, String) -> Unit
) {
    val context = LocalContext.current
    var rangeSpec by remember { mutableStateOf("1-3") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pisah / Ekstrak Halaman PDF") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onPickSource,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (sourceUri == null) "Pilih File PDF Sumber"
                        else resolveFileName(context, sourceUri),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedTextField(
                    value = rangeSpec,
                    onValueChange = { rangeSpec = it },
                    label = { Text("Halaman yang diekstrak") },
                    placeholder = { Text("Contoh: 1-3, 5, 8-10") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Gunakan koma untuk memisah dan tanda hubung untuk rentang (misal: 1-3, 5).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                enabled = sourceUri != null && rangeSpec.isNotBlank(),
                onClick = { sourceUri?.let { onConfirmSplit(it, rangeSpec.trim()) } }
            ) {
                Text("Ekstrak & Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

private fun resolveFileName(context: Context, uri: Uri): String {
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "File.pdf"
}
