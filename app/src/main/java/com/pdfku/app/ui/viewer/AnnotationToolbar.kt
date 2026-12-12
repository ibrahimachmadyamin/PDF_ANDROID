package com.pdfku.app.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.StrikethroughS
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.pdfku.app.model.EditTool

private val PaletteColors = listOf(
    0xFFFFEB3B.toInt(), // Yellow
    0xFF66BB6A.toInt(), // Green
    0xFF42A5F5.toInt(), // Light Blue
    0xFF1565C0.toInt(), // Dark Blue Ink
    0xFFE53935.toInt(), // Red
    0xFFAB47BC.toInt(), // Purple
    0xFF111111.toInt()  // Black
)

private val StrokeThicknesses = listOf(
    0.0025f to "Tipis",
    0.005f to "Sedang",
    0.010f to "Tebal"
)

@Composable
fun AnnotationToolbar(
    activeTool: EditTool,
    selectedColorArgb: Int,
    strokeWidthNorm: Float,
    canUndo: Boolean,
    canRedo: Boolean,
    hasUnsavedChanges: Boolean,
    onSelectTool: (EditTool) -> Unit,
    onSelectColor: (Int) -> Unit,
    onSelectStrokeWidth: (Float) -> Unit,
    onOpenSignaturePicker: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSaveClick: () -> Unit
) {
    Surface(
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // Color & Thickness row + fixed Undo/Redo/Save actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PaletteColors.forEach { argb ->
                        val selected = argb == selectedColorArgb
                        Box(
                            modifier = Modifier
                                .size(if (selected) 26.dp else 22.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable { onSelectColor(argb) }
                        )
                    }

                    if (activeTool == EditTool.PEN) {
                        Spacer(modifier = Modifier.width(8.dp))
                        StrokeThicknesses.forEach { (width, label) ->
                            val selected = kotlin.math.abs(width - strokeWidthNorm) < 0.001f
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.clickable { onSelectStrokeWidth(width) }
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = canUndo, onClick = onUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
                    }
                    IconButton(enabled = canRedo, onClick = onRedo) {
                        Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
                    }
                    FilledTonalIconButton(
                        enabled = hasUnsavedChanges,
                        onClick = onSaveClick
                    ) {
                        Icon(Icons.Default.Save, contentDescription = "Simpan PDF")
                    }
                }
            }

            HorizontalDivider()

            // Tool selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolButton(
                    icon = Icons.Default.PanTool,
                    label = "Geser",
                    selected = activeTool == EditTool.NONE,
                    onClick = { onSelectTool(EditTool.NONE) }
                )
                ToolButton(
                    icon = Icons.Default.BorderColor,
                    label = "Sorot",
                    selected = activeTool == EditTool.HIGHLIGHT,
                    onClick = { onSelectTool(EditTool.HIGHLIGHT) }
                )
                ToolButton(
                    icon = Icons.Default.FormatUnderlined,
                    label = "Garis Bawah",
                    selected = activeTool == EditTool.UNDERLINE,
                    onClick = { onSelectTool(EditTool.UNDERLINE) }
                )
                ToolButton(
                    icon = Icons.Default.StrikethroughS,
                    label = "Coret",
                    selected = activeTool == EditTool.STRIKETHROUGH,
                    onClick = { onSelectTool(EditTool.STRIKETHROUGH) }
                )
                ToolButton(
                    icon = Icons.Default.Draw,
                    label = "Pena",
                    selected = activeTool == EditTool.PEN,
                    onClick = { onSelectTool(EditTool.PEN) }
                )
                ToolButton(
                    icon = Icons.Default.TextFields,
                    label = "Teks",
                    selected = activeTool == EditTool.TEXT,
                    onClick = { onSelectTool(EditTool.TEXT) }
                )
                ToolButton(
                    icon = Icons.Default.Gesture,
                    label = "TTD",
                    selected = activeTool == EditTool.SIGNATURE,
                    onClick = {
                        onSelectTool(EditTool.SIGNATURE)
                        onOpenSignaturePicker()
                    }
                )
                ToolButton(
                    icon = Icons.Default.AutoFixNormal,
                    label = "Hapus",
                    selected = activeTool == EditTool.ERASER,
                    onClick = { onSelectTool(EditTool.ERASER) }
                )
            }
        }
    }
}

@Composable
private fun ToolButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        IconButton(
            onClick = onClick,
            colors = if (selected) {
                IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            } else {
                IconButtonDefaults.iconButtonColors()
            },
            modifier = Modifier.size(36.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(20.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

