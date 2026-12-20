package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.AppScreen
import com.example.ui.AppUiState
import com.example.ui.components.AppNavigationShell
import com.example.ui.components.CompactToolTile
import com.example.ui.theme.*

/**
 * Elgazzar PDF v5.0 — Dedicated "أدوات" Tab keeping Home screen calm and uncluttered.
 * Houses Offline PDF Utilities (Merge, Split, Compress, Images->PDF), Blank Math Graph Sheet,
 * Full Folder/File Browser (SAF), Image Gallery, and quick 4-Corner Keystone access.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsHubScreen(
    state: AppUiState,
    onNavigate: (AppScreen) -> Unit,
    onOpenMergePdf: () -> Unit,
    onOpenSplitPdf: () -> Unit,
    onOpenCompressPdf: () -> Unit,
    onOpenPageManager: () -> Unit,
    onOpenImagesToPdf: () -> Unit,
    onOpenGraphPlotter: () -> Unit,
    onOpenFolderBrowser: () -> Unit,
    onImportImageGallery: () -> Unit,
    onOpenKeystoneOverlay: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = state.deviceProfile.isProjectorOrTv || maxWidth >= 680.dp

        AppNavigationShell(
            currentScreen = AppScreen.TOOLS,
            isProjectorOrWide = isWide,
            usbConnectedCount = state.usb.volumes.size,
            discoveredPeersCount = state.network.discoveredPeers.size,
            onSelectScreen = onNavigate,
            topBar = {
                TopAppBar(
                    title = { Text("أدوات PDF والعرض", style = MaterialTheme.typography.titleLarge) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = NavyBackground,
                        titleContentColor = TextPrimary
                    )
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Text("أدوات ملفات PDF", style = MaterialTheme.typography.titleMedium, color = TextSecondary)
                }
                item {
                    val cols = if (isWide) 4 else 2
                    val pdfTools = listOf(
                        ToolSpec("إدارة صفحات PDF", "حذف، ترتيب، أو استخراج صفحة PNG", Icons.Default.AutoAwesomeMotion, TvFocusCyan, "tools_page_manager", onOpenPageManager),
                        ToolSpec("دمج PDF", "دمج ملفين أو أكثر بملف واحد", Icons.Default.MergeType, StatusGreen, "tools_merge_pdf", onOpenMergePdf),
                        ToolSpec("تقسيم PDF", "استخراج صفحات محددة", Icons.Default.ContentCut, StatusAmber, "tools_split_pdf", onOpenSplitPdf),
                        ToolSpec("ضغط PDF", "تقليل الحجم لذاكرة HY300A", Icons.Default.Compress, HeroVioletEnd, "tools_compress_pdf", onOpenCompressPdf),
                        ToolSpec("صور إلى PDF", "تحويل الصور إلى شرائح PDF", Icons.Default.PhotoLibrary, BrandBlue, "tools_img_to_pdf", onOpenImagesToPdf)
                    )
                    ToolGridRows(pdfTools, cols)
                }

                item {
                    Text("الرياضيات والملفات والعرض", style = MaterialTheme.typography.titleMedium, color = TextSecondary)
                }
                item {
                    val cols = if (isWide) 4 else 2
                    val extraTools = listOf(
                        ToolSpec("ورقة رياضيات بيانية", "رسم دوال ومحاور X-Y فورية", Icons.Default.Functions, TvFocusCyan, "tools_math", onOpenGraphPlotter),
                        ToolSpec("متصفح المجلدات", "استعراض مجلدات الجهاز و USB", Icons.Default.FolderOpen, StatusAmber, "tools_folder_browser", onOpenFolderBrowser),
                        ToolSpec("عرض الصور", "فتح صورة للعرض والشرح", Icons.Default.Collections, HeroTealEnd, "tools_gallery", onImportImageGallery),
                        ToolSpec("ضبط زوايا العرض", "تصحيح Keystone 4 زوايا فورًا", Icons.Default.CropFree, BrandBlue, "tools_keystone", onOpenKeystoneOverlay)
                    )
                    ToolGridRows(extraTools, cols)
                }
            }
        }
    }
}

private data class ToolSpec(
    val title: String,
    val subtitle: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val color: androidx.compose.ui.graphics.Color,
    val tag: String,
    val onClick: () -> Unit
)

@Composable
private fun ToolGridRows(tools: List<ToolSpec>, columns: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tools.chunked(columns).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowItems.forEach { t ->
                    CompactToolTile(
                        title = t.title,
                        subtitle = t.subtitle,
                        icon = t.icon,
                        accentColor = t.color,
                        tag = t.tag,
                        onClick = t.onClick,
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
