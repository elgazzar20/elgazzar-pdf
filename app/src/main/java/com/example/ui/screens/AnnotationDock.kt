package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.*
import com.example.ui.theme.*

/**
 * Sleek collapsible floating translucent dock for PDF Annotations & Mathematics Toolkit.
 */
@Composable
fun CollapsibleAnnotationDock(
    toolbar: AnnotationToolbarState,
    instruments: MathInstrumentState,
    helpers: PresentationHelpersState,
    currentGrid: GridOverlayType,
    canUndo: Boolean,
    canRedo: Boolean,
    onSelectTool: (AnnotationTool) -> Unit,
    onSelectShape: (GeometryShapeType) -> Unit,
    onSelectColor: (Color) -> Unit,
    onSelectStrokeWidth: (Int) -> Unit,
    onToggleSubBar: (String) -> Unit,
    onStampMathSymbol: (String) -> Unit,
    onOpenGraphPlotter: () -> Unit,
    onToggleMiniCalculator: () -> Unit = {},
    onToggleScratchpad: () -> Unit = {},
    onUpdateInstruments: ((MathInstrumentState) -> MathInstrumentState) -> Unit,
    onSelectGrid: (GridOverlayType) -> Unit,
    onInsertBlankGraphSlide: () -> Unit,
    onUpdateHelpers: ((PresentationHelpersState) -> PresentationHelpersState) -> Unit,
    onToggleTimer: () -> Unit,
    onResetTimer: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleInkVisibility: () -> Unit,
    onClearPage: () -> Unit,
    onExportPng: () -> Unit,
    onExportPdf: () -> Unit,
    onExportToUsb: () -> Unit = {},
    onCloseDock: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = NavySurface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, NavyBorderHighlight),
        shadowElevation = 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Contextual Sub-Bars
            AnimatedVisibility(visible = toolbar.showMathSymbolsBar) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(MATH_QUICK_SYMBOLS) { sym ->
                        Surface(
                            onClick = { onStampMathSymbol(sym) },
                            shape = RoundedCornerShape(10.dp),
                            color = NavySurfaceElevated,
                            border = BorderStroke(1.dp, NavyBorder),
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(sym, style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily), color = TvFocusCyan)
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = toolbar.showShapesBar) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GeometryShapeType.entries) { shape ->
                        val selected = toolbar.activeTool == AnnotationTool.SHAPE && toolbar.activeShape == shape
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectShape(shape) },
                            label = { Text(shape.arabicLabel, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = toolbar.showInstrumentsBar) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = instruments.showRuler,
                            onClick = { onUpdateInstruments { it.copy(showRuler = !it.showRuler) } },
                            label = { Text("مسطرة (جذب)") },
                            leadingIcon = { Icon(Icons.Default.Straighten, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = instruments.showProtractor,
                            onClick = { onUpdateInstruments { it.copy(showProtractor = !it.showProtractor) } },
                            label = { Text("منقلة 0-180°") },
                            leadingIcon = { Icon(Icons.Default.Architecture, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = instruments.showSetSquare,
                            onClick = { onUpdateInstruments { it.copy(showSetSquare = !it.showSetSquare) } },
                            label = { Text("مثلث قائم") },
                            leadingIcon = { Icon(Icons.Default.ChangeHistory, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = instruments.showCompass,
                            onClick = { onUpdateInstruments { it.copy(showCompass = !it.showCompass) } },
                            label = { Text("فرجار") },
                            leadingIcon = { Icon(Icons.Default.Adjust, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = toolbar.showGridBar) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GridOverlayType.entries) { grid ->
                        FilterChip(
                            selected = currentGrid == grid,
                            onClick = { onSelectGrid(grid) },
                            label = { Text(grid.arabicLabel, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = onInsertBlankGraphSlide,
                            label = { Text("+ صفحة بيانية") },
                            leadingIcon = { Icon(Icons.Default.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = toolbar.showHelpersBar) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = helpers.spotlightActive && helpers.spotlightMode == SpotlightMode.CIRCLE,
                            onClick = {
                                onSelectTool(AnnotationTool.SPOTLIGHT)
                                onUpdateHelpers { it.copy(spotlightActive = true, spotlightMode = SpotlightMode.CIRCLE) }
                            },
                            label = { Text("تسليط دائري") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = helpers.spotlightActive && helpers.spotlightMode == SpotlightMode.HORIZONTAL_BAND,
                            onClick = {
                                onSelectTool(AnnotationTool.SPOTLIGHT)
                                onUpdateHelpers { it.copy(spotlightActive = true, spotlightMode = SpotlightMode.HORIZONTAL_BAND) }
                            },
                            label = { Text("ستارة كشف سطور") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = helpers.magnifierActive,
                            onClick = {
                                if (helpers.magnifierActive) {
                                    onUpdateHelpers { it.copy(magnifierActive = false) }
                                    onSelectTool(AnnotationTool.NONE)
                                } else {
                                    onSelectTool(AnnotationTool.MAGNIFIER)
                                }
                            },
                            label = { Text("عدسة 2.5x") }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = onToggleTimer,
                            label = { Text(if (helpers.timerRunning) "إيقاف المؤقت" else "مؤقت الحصة") },
                            leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }
                    item {
                        AssistChip(
                            onClick = onResetTimer,
                            label = { Text("5 د") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = helpers.blackScreen,
                            onClick = { onUpdateHelpers { it.copy(blackScreen = !it.blackScreen) } },
                            label = { Text("شاشة سوداء") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = helpers.freezeScreen,
                            onClick = { onUpdateHelpers { it.copy(freezeScreen = !it.freezeScreen) } },
                            label = { Text("تجميد الشاشة") }
                        )
                    }
                }
            }

            // Primary Tools Row (scrollable for phones & crisp on landscape projector)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    DockToolButton(
                        icon = Icons.Default.PanToolAlt,
                        label = "تصفح",
                        selected = toolbar.activeTool == AnnotationTool.NONE,
                        onClick = { onSelectTool(AnnotationTool.NONE) }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Edit,
                        label = "قلم",
                        selected = toolbar.activeTool == AnnotationTool.PEN,
                        onClick = { onSelectTool(AnnotationTool.PEN) }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.BorderColor,
                        label = "تمييز",
                        selected = toolbar.activeTool == AnnotationTool.HIGHLIGHTER,
                        onClick = { onSelectTool(AnnotationTool.HIGHLIGHTER) }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.AutoFixOff,
                        label = "ممحاة",
                        selected = toolbar.activeTool == AnnotationTool.ERASER,
                        onClick = { onSelectTool(AnnotationTool.ERASER) }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Category,
                        label = "أشكال",
                        selected = toolbar.showShapesBar || toolbar.activeTool == AnnotationTool.SHAPE,
                        onClick = { onToggleSubBar("shapes") }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Straighten,
                        label = "أدوات هندسية",
                        selected = toolbar.showInstrumentsBar,
                        onClick = { onToggleSubBar("instruments") }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.GridOn,
                        label = "شبكة",
                        selected = toolbar.showGridBar || currentGrid != GridOverlayType.NONE,
                        onClick = { onToggleSubBar("grid") }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Functions,
                        label = "راسم دوال",
                        selected = false,
                        onClick = onOpenGraphPlotter
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Calculate,
                        label = "آلة حاسبة",
                        selected = false,
                        onClick = onToggleMiniCalculator
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.NoteAlt,
                        label = "مسودة",
                        selected = false,
                        onClick = onToggleScratchpad
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Title,
                        label = "رموز/نص",
                        selected = toolbar.showMathSymbolsBar || toolbar.activeTool == AnnotationTool.TEXT,
                        onClick = {
                            onSelectTool(AnnotationTool.TEXT)
                            onToggleSubBar("symbols")
                        }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Flare,
                        label = "ليزر",
                        selected = toolbar.activeTool == AnnotationTool.LASER,
                        onClick = { onSelectTool(AnnotationTool.LASER) }
                    )
                }
                item {
                    DockToolButton(
                        icon = Icons.Default.Highlight,
                        label = "مساعد المعلم",
                        selected = toolbar.showHelpersBar,
                        onClick = { onToggleSubBar("helpers") }
                    )
                }
            }

            HorizontalDivider(color = NavyBorder)

            // Bottom Row: Ink Colors, Stroke Widths, Undo/Redo, Hide Ink, Clear, Export PNG / PDF
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Colors & widths
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    InkColors.forEach { color ->
                        val isSel = toolbar.selectedColor == color
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (isSel) 2.5.dp else 1.dp,
                                    color = if (isSel) TvFocusCyan else NavyBorderHighlight,
                                    shape = CircleShape
                                )
                                .clickable { onSelectColor(color) }
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    listOf("ر", "م", "ع").forEachIndexed { idx, tag ->
                        val isSel = toolbar.strokeWidthIndex == idx
                        Surface(
                            onClick = { onSelectStrokeWidth(idx) },
                            shape = CircleShape,
                            color = if (isSel) BrandBlue else NavySurfaceElevated
                        ) {
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(tag, style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                    }
                }

                // Actions: Undo, Redo, Hide, Clear, Save PNG, Export PDF, Close
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.testTag("ann_undo")) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "تراجع", tint = if (canUndo) TextPrimary else TextMuted)
                        }
                    }
                    item {
                        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.testTag("ann_redo")) {
                            Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "إعادة", tint = if (canRedo) TextPrimary else TextMuted)
                        }
                    }
                    item {
                        IconButton(onClick = onToggleInkVisibility) {
                            Icon(
                                if (toolbar.showInk) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "إظهار/إخفاء الشرح",
                                tint = if (toolbar.showInk) TvFocusCyan else TextMuted
                            )
                        }
                    }
                    item {
                        IconButton(onClick = onClearPage) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "مسح الصفحة", tint = StatusRed)
                        }
                    }
                    item {
                        AssistChip(
                            onClick = onExportPng,
                            label = { Text("PNG") },
                            modifier = Modifier.testTag("export_png_btn")
                        )
                    }
                    item {
                        Spacer(Modifier.width(4.dp))
                        AssistChip(
                            onClick = onExportPdf,
                            label = { Text("حفظ PDF") },
                            modifier = Modifier.testTag("export_pdf_btn")
                        )
                    }
                    item {
                        Spacer(Modifier.width(4.dp))
                        AssistChip(
                            onClick = onExportToUsb,
                            label = { Text("حفظ على USB") },
                            leadingIcon = { Icon(Icons.Default.Usb, contentDescription = null, modifier = Modifier.size(15.dp)) },
                            modifier = Modifier.testTag("export_usb_btn")
                        )
                    }
                    item {
                        IconButton(onClick = onCloseDock) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "إخفاء شريط الأدوات", tint = TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockToolButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) BrandBlue.copy(alpha = 0.30f) else NavySurfaceElevated,
        border = BorderStroke(1.dp, if (selected) TvFocusCyan else NavyBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = label, tint = if (selected) TvFocusCyan else TextPrimary, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) Color.White else TextSecondary)
        }
    }
}
