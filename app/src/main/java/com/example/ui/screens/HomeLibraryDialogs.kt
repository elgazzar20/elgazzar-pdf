package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DocumentType
import com.example.data.RecentDocument
import com.example.ui.AppUiState
import com.example.ui.components.formatFileSize
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun HomeLibraryDialogs(
    state: AppUiState,
    showNewCollectionDialog: Boolean,
    onDismissNewCollection: () -> Unit,
    onCreateCollection: (String) -> Unit,
    tagTargetDoc: RecentDocument?,
    onDismissTagTarget: () -> Unit,
    onToggleDocTag: (RecentDocument, String) -> Unit,
    renameTargetDoc: RecentDocument?,
    onDismissRenameTarget: () -> Unit,
    onRenameDocLabel: (RecentDocument, String) -> Unit,
    infoTargetDoc: RecentDocument?,
    onDismissInfoTarget: () -> Unit,
    deleteTargetDoc: RecentDocument?,
    onDismissDeleteTarget: () -> Unit,
    onDeleteDoc: (RecentDocument) -> Unit
) {
    if (showNewCollectionDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onDismissNewCollection,
            containerColor = NavySurfaceElevated,
            title = { Text("إنشاء تصنيف جديد", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم التصنيف (مثل: فيزياء، الصف الثالث)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateCollection(name)
                        onDismissNewCollection()
                    },
                    enabled = name.isNotBlank()
                ) { Text("إضافة") }
            },
            dismissButton = {
                TextButton(onClick = onDismissNewCollection) { Text("إلغاء") }
            }
        )
    }

    tagTargetDoc?.let { target ->
        val liveTags = remember(target, state.docTagsMap) {
            state.recentDocuments.firstOrNull { it.id == target.id }?.tags
                ?: state.devicePdfs.firstOrNull { it.id == target.id }?.tags
                ?: target.tags
        }
        AlertDialog(
            onDismissRequest = onDismissTagTarget,
            containerColor = NavySurfaceElevated,
            title = { Text("تصنيفات: ${target.effectiveTitle}", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.collections.forEach { tag ->
                        val checked = liveTags.contains(tag)
                        Surface(
                            onClick = { onToggleDocTag(target, tag) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (checked) BrandBlue.copy(alpha = 0.18f) else NavySurface,
                            border = BorderStroke(1.dp, if (checked) BrandBlue else NavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(tag, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
                                Checkbox(checked = checked, onCheckedChange = { onToggleDocTag(target, tag) })
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissTagTarget) { Text("تم") }
            }
        )
    }

    renameTargetDoc?.let { target ->
        var labelText by remember(target.id) { mutableStateOf(target.effectiveTitle) }
        AlertDialog(
            onDismissRequest = onDismissRenameTarget,
            containerColor = NavySurfaceElevated,
            title = { Text("تغيير اسم العرض", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "يغيّر الاسم الظاهر داخل Elgazzar PDF دون تعديل أو نقل الملف الأصلي.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = labelText,
                        onValueChange = { labelText = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRenameDocLabel(target, labelText)
                    onDismissRenameTarget()
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = onDismissRenameTarget) { Text("إلغاء") }
            }
        )
    }

    infoTargetDoc?.let { target ->
        val dateStr = remember(target.lastOpenedMillis) {
            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(target.lastOpenedMillis))
        }
        AlertDialog(
            onDismissRequest = onDismissInfoTarget,
            containerColor = NavySurfaceElevated,
            title = { Text("معلومات الملف", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الاسم: ${target.effectiveTitle}", color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                    if (target.displayLabel != null) {
                        Text("الاسم الأصلي: ${target.name}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("الحجم: ${formatFileSize(target.fileSizeBytes)}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    if (target.type == DocumentType.PDF && target.pageCount > 0) {
                        Text("عدد الصفحات: ${target.pageCount} (آخر صفحة: ${target.lastPage + 1})", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("المصدر: ${target.sourceLabel}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Text("آخر فتح: $dateStr", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    if (!target.localPath.isNullOrBlank()) {
                        Text("المسار: ${target.localPath}", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissInfoTarget) { Text("إغلاق") }
            }
        )
    }

    deleteTargetDoc?.let { target ->
        AlertDialog(
            onDismissRequest = onDismissDeleteTarget,
            containerColor = NavySurfaceElevated,
            title = { Text("تأكيد الحذف", color = TextPrimary) },
            text = {
                Text(
                    "هل تريد حذف «${target.effectiveTitle}» من القائمة (ومسح النسخة المحلية إن كانت قابلة للكتابة)؟",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteDoc(target)
                        onDismissDeleteTarget()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandRed)
                ) { Text("حذف", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteTarget) { Text("إلغاء") }
            }
        )
    }
}
