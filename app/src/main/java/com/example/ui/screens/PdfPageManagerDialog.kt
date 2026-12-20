package com.example.ui.screens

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DocumentType
import com.example.data.RecentDocument
import com.example.pdf.PdfUtilitiesEngine
import com.example.ui.theme.*

/**
 * Offline PDF Page Manager for Elgazzar PDF v5.0:
 * - Delete unwanted pages
 * - Reorder pages Up / Down
 * - Extract any single page as a high-contrast PNG image
 * - Shows live progress bar and cooperative Cancel button
 */
@Composable
fun PdfPageManagerDialog(
    pdfDocs: List<RecentDocument>,
    isBusy: Boolean,
    progress: Float?,
    onCancel: () -> Unit,
    onSaveReorderedPdf: (doc: RecentDocument, zeroBasedOrder: List<Int>, title: String) -> Unit,
    onExtractPagePng: (doc: RecentDocument, pageIndex: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val onlyPdfs = remember(pdfDocs) { pdfDocs.filter { it.type == DocumentType.PDF } }
    var selectedDoc by remember { mutableStateOf(onlyPdfs.firstOrNull()) }
    var pageOrder by remember { mutableStateOf<List<Int>>(emptyList()) }
    var loadingPages by remember { mutableStateOf(false) }
    var outputTitle by remember { mutableStateOf("ملف_مرتب") }

    LaunchedEffect(selectedDoc?.id) {
        val doc = selectedDoc ?: return@LaunchedEffect
        loadingPages = true
        val count = PdfUtilitiesEngine.getPdfPageCount(ctx, doc).coerceAtLeast(1)
        pageOrder = (0 until count).toList()
        outputTitle = doc.effectiveTitle.substringBeforeLast(".") + "_pages"
        loadingPages = false
    }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = NavySurface,
            border = BorderStroke(1.dp, NavyBorderHighlight),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 540.dp)
                .heightIn(max = 660.dp)
                .testTag("pdf_page_manager_dialog")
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AutoAwesomeMotion, contentDescription = null, tint = TvFocusCyan)
                        Text("إدارة صفحات PDF", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    IconButton(onClick = onDismiss, enabled = !isBusy) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                // Source PDF selector
                Text("اختر الملف:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                LazyColumn(
                    modifier = Modifier.heightIn(max = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(onlyPdfs, key = { _, d -> d.id }) { _, doc ->
                        val active = selectedDoc?.id == doc.id
                        Surface(
                            onClick = { if (!isBusy) selectedDoc = doc },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) BrandBlue.copy(alpha = 0.22f) else NavyBackground,
                            border = BorderStroke(1.dp, if (active) TvFocusCyan else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    doc.effectiveTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (doc.pageCount > 0) {
                                    Text("${doc.pageCount} ص", style = MaterialTheme.typography.labelSmall, color = TvFocusCyan)
                                }
                            }
                        }
                    }
                }

                // Pages list (Reorder / Delete / Extract PNG)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "ترتيب الصفحات (${pageOrder.size} صفحة):",
                        style = MaterialTheme.typography.labelMedium,
                        color = TvFocusCyan
                    )
                    if (selectedDoc != null && !loadingPages) {
                        TextButton(
                            onClick = {
                                val doc = selectedDoc ?: return@TextButton
                                val count = maxOf(doc.pageCount, pageOrder.maxOrNull()?.plus(1) ?: 1)
                                pageOrder = (0 until count).toList()
                            },
                            enabled = !isBusy
                        ) { Text("استعادة الكل", color = StatusAmber) }
                    }
                }

                if (loadingPages) {
                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BrandBlue)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false).heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(pageOrder, key = { idx, origPage -> "${idx}_${origPage}" }) { listIdx, origPageIdx ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = NavyBackground,
                                border = BorderStroke(1.dp, NavyBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${listIdx + 1}. صفحة رقم ${origPageIdx + 1}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                if (listIdx > 0) {
                                                    val mut = pageOrder.toMutableList()
                                                    val tmp = mut[listIdx - 1]
                                                    mut[listIdx - 1] = mut[listIdx]
                                                    mut[listIdx] = tmp
                                                    pageOrder = mut
                                                }
                                            },
                                            enabled = listIdx > 0 && !isBusy
                                        ) {
                                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "تحريك لأعلى", tint = TextPrimary)
                                        }
                                        IconButton(
                                            onClick = {
                                                if (listIdx < pageOrder.lastIndex) {
                                                    val mut = pageOrder.toMutableList()
                                                    val tmp = mut[listIdx + 1]
                                                    mut[listIdx + 1] = mut[listIdx]
                                                    mut[listIdx] = tmp
                                                    pageOrder = mut
                                                }
                                            },
                                            enabled = listIdx < pageOrder.lastIndex && !isBusy
                                        ) {
                                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "تحريك لأسفل", tint = TextPrimary)
                                        }
                                        IconButton(
                                            onClick = { selectedDoc?.let { onExtractPagePng(it, origPageIdx) } },
                                            enabled = !isBusy
                                        ) {
                                            Icon(Icons.Default.Image, contentDescription = "استخراج كصورة PNG", tint = StatusGreen)
                                        }
                                        IconButton(
                                            onClick = {
                                                if (pageOrder.size > 1) {
                                                    val mut = pageOrder.toMutableList()
                                                    mut.removeAt(listIdx)
                                                    pageOrder = mut
                                                }
                                            },
                                            enabled = pageOrder.size > 1 && !isBusy
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "حذف الصفحة", tint = BrandRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = outputTitle,
                    onValueChange = { outputTitle = it },
                    label = { Text("اسم الملف الناتج") },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                )

                if (isBusy) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { (progress ?: 0.25f).coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            color = BrandBlue,
                            trackColor = NavyBorder
                        )
                        OutlinedButton(
                            onClick = onCancel,
                            border = BorderStroke(1.dp, BrandRed),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("إلغاء العملية", color = BrandRed)
                        }
                    }
                } else {
                    Button(
                        onClick = { selectedDoc?.let { onSaveReorderedPdf(it, pageOrder, outputTitle) } },
                        enabled = selectedDoc != null && pageOrder.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("confirm_page_manager_btn")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Text("حفظ PDF الجديد (${pageOrder.size} ص)", color = Color.White)
                    }
                }
            }
        }
    }
}
