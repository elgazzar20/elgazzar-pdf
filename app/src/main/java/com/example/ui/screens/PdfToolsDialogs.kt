package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.example.data.DocumentType
import com.example.data.PdfCompressionPreset
import com.example.data.RecentDocument
import com.example.ui.components.formatFileSize
import com.example.ui.theme.*

@Composable
fun MergePdfDialog(
    pdfDocs: List<RecentDocument>,
    isBusy: Boolean,
    progress: Float? = null,
    onCancel: () -> Unit = {},
    onPickExtraPdf: () -> Unit,
    onMerge: (selectedDocs: List<RecentDocument>, title: String) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedIds = remember { mutableStateListOf<String>() }
    var title by remember { mutableStateOf("ملف_مدمج") }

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
                .heightIn(max = 620.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.MergeType, contentDescription = null, tint = TvFocusCyan)
                        Text("دمج ملفات PDF", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم الملف المدمج الناتج") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "اختر ملفين أو أكثر بالترتيب (${selectedIds.size} محدد)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selectedIds.size >= 2) StatusGreen else TextSecondary
                    )
                    TextButton(onClick = onPickExtraPdf) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("استيراد PDF")
                    }
                }

                val onlyPdfs = remember(pdfDocs) { pdfDocs.filter { it.type == DocumentType.PDF } }
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(onlyPdfs, key = { it.id }) { doc ->
                        val orderIdx = selectedIds.indexOf(doc.id)
                        val checked = orderIdx >= 0
                        Surface(
                            onClick = {
                                if (checked) selectedIds.remove(doc.id) else selectedIds.add(doc.id)
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (checked) BrandBlue.copy(alpha = 0.22f) else NavyBackground,
                            border = BorderStroke(1.dp, if (checked) TvFocusCyan else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(checked = checked, onCheckedChange = {
                                    if (checked) selectedIds.remove(doc.id) else selectedIds.add(doc.id)
                                })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(doc.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${doc.pageCount} صفحة • ${formatFileSize(doc.fileSizeBytes)}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                                if (checked) {
                                    Surface(shape = RoundedCornerShape(8.dp), color = TvFocusCyan) {
                                        Text(
                                            text = "#${orderIdx + 1}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = NavyBackground,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (isBusy) {
                    UtilityProgressWithCancel(progress = progress, label = "جارٍ دمج الصفحات...", onCancel = onCancel)
                } else {
                    Button(
                        onClick = {
                            val ordered = selectedIds.mapNotNull { id -> onlyPdfs.firstOrNull { it.id == id } }
                            onMerge(ordered, title)
                        },
                        enabled = selectedIds.size >= 2,
                        colors = ButtonDefaults.buttonColors(containerColor = HeroEmeraldEnd),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("confirm_merge_pdf_btn")
                    ) {
                        Icon(Icons.Default.MergeType, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("دمج ${selectedIds.size} ملفات وحفظ الناتج")
                    }
                }
            }
        }
    }
}

@Composable
fun SplitPdfDialog(
    pdfDocs: List<RecentDocument>,
    isBusy: Boolean,
    progress: Float? = null,
    onCancel: () -> Unit = {},
    onSplit: (doc: RecentDocument, rangeExpr: String, title: String) -> Unit,
    onDismiss: () -> Unit
) {
    val onlyPdfs = remember(pdfDocs) { pdfDocs.filter { it.type == DocumentType.PDF } }
    var selectedDoc by remember { mutableStateOf(onlyPdfs.firstOrNull()) }
    var rangeExpr by remember { mutableStateOf("1-2") }
    var title by remember { mutableStateOf("صفحات_مستخرجة") }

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
                .heightIn(max = 620.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, tint = StatusAmber)
                        Text("تقسيم واستخراج صفحات PDF", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                Text("اختر ملف PDF:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                LazyColumn(
                    modifier = Modifier.heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(onlyPdfs, key = { it.id }) { doc ->
                        val active = selectedDoc?.id == doc.id
                        Surface(
                            onClick = {
                                selectedDoc = doc
                                rangeExpr = if (doc.pageCount > 1) "1-${minOf(2, doc.pageCount)}" else "1"
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) BrandBlue.copy(alpha = 0.22f) else NavyBackground,
                            border = BorderStroke(1.dp, if (active) TvFocusCyan else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(doc.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text("${doc.pageCount} ص", style = MaterialTheme.typography.labelMedium, color = TvFocusCyan)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = rangeExpr,
                    onValueChange = { rangeExpr = it },
                    label = { Text("نطاق الصفحات (مثال: 1-3, 5)") },
                    supportingText = {
                        selectedDoc?.let { Text("الصفحات المتاحة في الملف: 1 إلى ${it.pageCount}", color = TextSecondary) }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم الملف المستخرج") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (isBusy) {
                    UtilityProgressWithCancel(progress = progress, label = "جارٍ استخراج الصفحات...", onCancel = onCancel)
                } else {
                    Button(
                        onClick = { selectedDoc?.let { onSplit(it, rangeExpr, title) } },
                        enabled = selectedDoc != null && rangeExpr.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = StatusAmber),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("confirm_split_pdf_btn")
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, tint = NavyBackground)
                        Spacer(Modifier.width(8.dp))
                        Text("تقسيم وتصدير PDF جديد", color = NavyBackground)
                    }
                }
            }
        }
    }
}

@Composable
fun CompressPdfDialog(
    pdfDocs: List<RecentDocument>,
    isBusy: Boolean,
    progress: Float? = null,
    onCancel: () -> Unit = {},
    onCompress: (doc: RecentDocument, preset: PdfCompressionPreset, title: String) -> Unit,
    onDismiss: () -> Unit
) {
    val onlyPdfs = remember(pdfDocs) { pdfDocs.filter { it.type == DocumentType.PDF } }
    var selectedDoc by remember { mutableStateOf(onlyPdfs.firstOrNull()) }
    var preset by remember { mutableStateOf(PdfCompressionPreset.LIGHT_720) }
    var title by remember { mutableStateOf("PDF_مضغوط_للبروجكتور") }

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
                .heightIn(max = 620.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Compress, contentDescription = null, tint = HeroVioletEnd)
                        Text("ضغط PDF (توفير ذاكرة 8GB)", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                    }
                }

                LazyColumn(
                    modifier = Modifier.heightIn(max = 170.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(onlyPdfs, key = { it.id }) { doc ->
                        val active = selectedDoc?.id == doc.id
                        Surface(
                            onClick = { selectedDoc = doc },
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) HeroVioletStart.copy(alpha = 0.28f) else NavyBackground,
                            border = BorderStroke(1.dp, if (active) TvFocusCyan else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(doc.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(formatFileSize(doc.fileSizeBytes), style = MaterialTheme.typography.labelMedium, color = TvFocusCyan)
                            }
                        }
                    }
                }

                Text("مستوى الضغط والدقة:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PdfCompressionPreset.entries.forEach { p ->
                        val sel = preset == p
                        Surface(
                            onClick = { preset = p },
                            shape = RoundedCornerShape(14.dp),
                            color = if (sel) BrandBlue.copy(alpha = 0.22f) else NavyBackground,
                            border = BorderStroke(1.dp, if (sel) TvFocusCyan else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(p.arabicLabel, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    Text(p.hint, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                }
                                RadioButton(selected = sel, onClick = { preset = p })
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("اسم الملف المضغوط") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (isBusy) {
                    UtilityProgressWithCancel(progress = progress, label = "جارٍ ضغط الصفحات...", onCancel = onCancel)
                } else {
                    Button(
                        onClick = { selectedDoc?.let { onCompress(it, preset, title) } },
                        enabled = selectedDoc != null,
                        colors = ButtonDefaults.buttonColors(containerColor = HeroVioletEnd),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("confirm_compress_pdf_btn")
                    ) {
                        Icon(Icons.Default.Compress, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("ضغط PDF وحفظه")
                    }
                }
            }
        }
    }
}

@Composable
private fun UtilityProgressWithCancel(
    progress: Float?,
    label: String,
    onCancel: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = TvFocusCyan)
            Text(
                "${((progress ?: 0.1f) * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                color = TextPrimary
            )
        }
        LinearProgressIndicator(
            progress = { (progress ?: 0.15f).coerceIn(0.05f, 1f) },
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
}

@Composable
fun PdfUtilityOutcomeDialog(
    outcome: com.example.data.PdfUtilityOutcome,
    onOpenNow: () -> Unit,
    onSendToProjector: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavySurfaceElevated,
        icon = { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusGreen, modifier = Modifier.size(34.dp)) },
        title = { Text("تم الحفظ بنجاح", color = TextPrimary) },
        text = { Text(outcome.summaryMessage, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onSendToProjector,
                    border = BorderStroke(1.dp, StatusGreen),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.CastConnected, contentDescription = null, tint = StatusGreen, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("إرسال للبروجكتور", color = TextPrimary)
                }
                Button(
                    onClick = onOpenNow,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("فتح الآن")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}

