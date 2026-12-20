package com.example.ui.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PageBookmark
import com.example.pdf.LowRamPdfEngine
import com.example.pdf.PdfOutlineNode
import com.example.pdf.PdfSearchHit
import com.example.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Phase 6.3 & 6.4: Unified In-PDF Full-Text Search (Arabic & English via PDFium),
 * Book Outline / Table of Contents (TOC) + Bookmarks, and Multi-Column Page Thumbnail Grid.
 */
@Composable
fun PdfSearchAndOutlineDialog(
    initialTab: Int = 0, // 0 = Search, 1 = Outline/Bookmarks, 2 = Thumbnail Grid
    totalPages: Int,
    currentPage: Int,
    bookmarks: List<PageBookmark>,
    outlineNodes: List<PdfOutlineNode>,
    pdfEngine: LowRamPdfEngine,
    onRunTextSearch: suspend (String) -> List<PdfSearchHit>,
    onJumpToPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember { mutableIntStateOf(initialTab) }
    var query by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var hits by remember { mutableStateOf<List<PdfSearchHit>>(emptyList()) }
    var searchedOnce by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var searchJob by remember { mutableStateOf<Job?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NavySurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("التنقل والبحث داخل الملف", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = TextSecondary)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 340.dp, max = 470.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        leadingIcon = { Icon(Icons.Default.Search, null, Modifier.size(16.dp)) },
                        label = { Text("بحث نصي") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        leadingIcon = { Icon(Icons.Default.List, null, Modifier.size(16.dp)) },
                        label = { Text("الفهرس") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        leadingIcon = { Icon(Icons.Default.GridView, null, Modifier.size(16.dp)) },
                        label = { Text("الصفحات") },
                        modifier = Modifier.weight(1f)
                    )
                }

                when (activeTab) {
                    0 -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = { Text("ابحث عن كلمة عربية أو إنجليزية...") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (query.isNotBlank()) {
                                        searchJob?.cancel()
                                        searchJob = scope.launch {
                                            isSearching = true
                                            hits = onRunTextSearch(query)
                                            searchedOnce = true
                                            isSearching = false
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                            ) {
                                Text("بحث")
                            }
                        }

                        if (isSearching) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TvFocusCyan)
                        }

                        if (hits.isEmpty() && searchedOnce && !isSearching) {
                            Text(
                                "لا توجد نتائج مطابقة (أو الملف عبارة عن صور ممسوحة ضوئياً بدون طبقة نص).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(hits) { hit ->
                                    Surface(
                                        onClick = {
                                            onJumpToPage(hit.pageIndex)
                                            onDismiss()
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        color = NavySurfaceElevated,
                                        border = BorderStroke(1.dp, NavyBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(10.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    "صفحة ${hit.pageIndex + 1}",
                                                    color = TvFocusCyan,
                                                    fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.labelMedium
                                                )
                                                Text(
                                                    "${hit.matchCountOnPage} تطابق",
                                                    color = StatusGreen,
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                hit.snippet,
                                                color = TextPrimary,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (bookmarks.isNotEmpty()) {
                                item {
                                    Text("العلامات المرجعية المحفوظة", color = StatusAmber, style = MaterialTheme.typography.labelMedium)
                                }
                                items(bookmarks) { bm ->
                                    Surface(
                                        onClick = {
                                            onJumpToPage(bm.pageIndex)
                                            onDismiss()
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = NavySurfaceElevated,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(Icons.Default.Bookmark, null, tint = StatusAmber, modifier = Modifier.size(18.dp))
                                            Text(
                                                bm.note.ifBlank { "علامة مرجعية" },
                                                color = TextPrimary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1
                                            )
                                            Text("ص ${bm.pageIndex + 1}", color = TvFocusCyan, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }

                            item {
                                Text("فهرس الكتاب (TOC)", color = TvFocusCyan, style = MaterialTheme.typography.labelMedium)
                            }
                            if (outlineNodes.isEmpty()) {
                                item {
                                    Text("لا يحتوي هذا الملف على فهرس مدمج.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                                }
                            } else {
                                items(outlineNodes) { node ->
                                    Surface(
                                        onClick = {
                                            onJumpToPage(node.pageIndex)
                                            onDismiss()
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = NavySurfaceElevated,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = (node.depth * 12).dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                node.title,
                                                color = TextPrimary,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text("ص ${node.pageIndex + 1}", color = TvFocusCyan, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 92.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(totalPages) { pageIdx ->
                                GridPageThumbCard(
                                    pageIndex = pageIdx,
                                    isSelected = pageIdx == currentPage,
                                    pdfEngine = pdfEngine,
                                    onClick = {
                                        onJumpToPage(pageIdx)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
private fun GridPageThumbCard(
    pageIndex: Int,
    isSelected: Boolean,
    pdfEngine: LowRamPdfEngine,
    onClick: () -> Unit
) {
    var bmp by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pageIndex) {
        bmp = pdfEngine.renderPage(pageIndex, targetWidthPx = 160, isThumbnail = true)
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = NavySurfaceElevated,
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) TvFocusCyan else NavyBorder),
        modifier = Modifier
            .aspectRatio(0.74f)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            val valid = bmp?.takeIf { !it.isRecycled }
            if (valid != null) {
                Image(
                    bitmap = valid.asImageBitmap(),
                    contentDescription = "صفحة ${pageIndex + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "${pageIndex + 1}",
                    color = if (isSelected) TvFocusCyan else Color.White,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}
