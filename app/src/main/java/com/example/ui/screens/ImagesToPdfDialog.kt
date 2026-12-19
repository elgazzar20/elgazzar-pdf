package com.example.ui.screens

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.*

@Composable
fun ImagesToPdfDialog(
    selectedUris: List<Uri>,
    onPickImages: () -> Unit,
    onReorderImages: (List<Uri>) -> Unit,
    onClearSelection: () -> Unit,
    onCreatePdf: (title: String, landscape: Boolean, marginPx: Int, fillPage: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("عرض_الصور") }
    var landscape by remember { mutableStateOf(true) }
    var marginPx by remember { mutableStateOf(24) } // 0=بدون, 24=قياسي, 56=واسع
    var fillPage by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = NavySurface,
            border = BorderStroke(1.dp, NavyBorderHighlight),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(max = 640.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تحويل الصور إلى PDF", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم ملف PDF الناتج") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = landscape,
                        onClick = { landscape = true },
                        label = { Text("عرضي 16:9") }
                    )
                    FilterChip(
                        selected = !landscape,
                        onClick = { landscape = false },
                        label = { Text("طولي A4") }
                    )
                    FilterChip(
                        selected = fillPage,
                        onClick = { fillPage = !fillPage },
                        label = { Text(if (fillPage) "ملء الشريحة" else "احتواء كامل") }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("الهوامش:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    listOf(0 to "بدون", 24 to "قياسي", 56 to "واسع").forEach { (px, label) ->
                        FilterChip(
                            selected = marginPx == px,
                            onClick = { marginPx = px },
                            label = { Text(label) }
                        )
                    }
                }

                // Selected images reorder list
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = NavyBackground,
                    border = BorderStroke(1.dp, NavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (selectedUris.isEmpty()) "لم يتم اختيار صور بعد" else "تم اختيار ${selectedUris.size} صورة (رتّب بالأسهم)",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selectedUris.isEmpty()) TextSecondary else StatusGreen
                            )
                            if (selectedUris.isNotEmpty()) {
                                TextButton(onClick = onClearSelection) { Text("مسح", color = StatusRed) }
                            }
                        }

                        if (selectedUris.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier.heightIn(max = 150.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                itemsIndexed(selectedUris) { idx, uri ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${idx + 1}. ${uri.lastPathSegment?.substringAfterLast('/') ?: "صورة ${idx + 1}"}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row {
                                            IconButton(
                                                onClick = {
                                                    if (idx > 0) {
                                                        val copy = selectedUris.toMutableList()
                                                        val item = copy.removeAt(idx)
                                                        copy.add(idx - 1, item)
                                                        onReorderImages(copy)
                                                    }
                                                },
                                                enabled = idx > 0
                                            ) {
                                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "نقل لأعلى", tint = TvFocusCyan)
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (idx < selectedUris.lastIndex) {
                                                        val copy = selectedUris.toMutableList()
                                                        val item = copy.removeAt(idx)
                                                        copy.add(idx + 1, item)
                                                        onReorderImages(copy)
                                                    }
                                                },
                                                enabled = idx < selectedUris.lastIndex
                                            ) {
                                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "نقل لأسفل", tint = TvFocusCyan)
                                            }
                                            IconButton(
                                                onClick = {
                                                    val copy = selectedUris.toMutableList()
                                                    copy.removeAt(idx)
                                                    onReorderImages(copy)
                                                }
                                            ) {
                                                Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الصورة", tint = StatusRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = onPickImages,
                    modifier = Modifier.fillMaxWidth().testTag("pick_images_for_pdf_btn")
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("اختيار الصور من المعرض (Photo Picker)")
                }

                Button(
                    onClick = { onCreatePdf(title, landscape, marginPx, fillPage) },
                    enabled = selectedUris.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = HeroEmeraldEnd),
                    modifier = Modifier.fillMaxWidth().testTag("create_pdf_from_images_btn")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("إنشاء ملف PDF وفتحه")
                }
            }
        }
    }
}
