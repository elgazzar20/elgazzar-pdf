package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.data.KeystoneState
import com.example.pdf.LowRamPdfEngine
import com.example.projector.KeystoneProjectionEngine
import com.example.ui.theme.BrandBlue
import com.example.ui.theme.NavyBorder
import com.example.ui.theme.NavySurfaceElevated
import com.example.ui.theme.TvFocusCyan

@Composable
internal fun ContinuousPdfScrollView(
    totalPages: Int,
    pdfEngine: LowRamPdfEngine,
    colorMatrixVals: FloatArray?,
    keystone: KeystoneState,
    onPageVisible: (Int) -> Unit,
    onTap: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .clickable { onTap() },
        contentPadding = PaddingValues(top = 68.dp, bottom = 72.dp, start = 10.dp, end = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items((0 until totalPages).toList(), key = { it }) { pageIdx ->
            var bmp by remember(pageIdx) { mutableStateOf(pdfEngine.getCachedPage(pageIdx)) }
            LaunchedEffect(pageIdx) {
                onPageVisible(pageIdx)
                if (bmp == null) {
                    bmp = pdfEngine.renderPage(pageIdx)
                }
            }
            val currentBmp = bmp
            val aspect = if (currentBmp != null && !currentBmp.isRecycled && currentBmp.height > 0) {
                (currentBmp.width.toFloat() / currentBmp.height.toFloat()).coerceIn(0.45f, 2.2f)
            } else 0.72f

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (keystone.isIdentity) Color.White else Color.Black,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
            ) {
                if (currentBmp != null && !currentBmp.isRecycled) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cw = size.width
                        val ch = size.height
                        val warp = KeystoneProjectionEngine.buildWarpMatrix(cw, ch, keystone)
                        drawIntoCanvas { c ->
                            val native = c.nativeCanvas
                            native.save()
                            native.concat(warp)
                            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                            colorMatrixVals?.let { vals ->
                                paint.colorFilter = android.graphics.ColorMatrixColorFilter(vals)
                            }
                            native.drawBitmap(currentBmp, null, RectF(0f, 0f, cw, ch), paint)
                            native.restore()
                        }
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BrandBlue)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PageThumbnailTile(
    pageIndex: Int,
    isBlankExtra: Boolean,
    selected: Boolean,
    pdfEngine: LowRamPdfEngine,
    onClick: () -> Unit
) {
    var thumb by remember(pageIndex) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(pageIndex, isBlankExtra) {
        if (!isBlankExtra) {
            thumb = pdfEngine.renderPage(pageIndex, targetWidthPx = 180, isThumbnail = true)
        }
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (isBlankExtra) NavySurfaceElevated else Color.White,
        border = BorderStroke(if (selected) 2.5.dp else 1.dp, if (selected) TvFocusCyan else NavyBorder),
        modifier = Modifier.size(width = 86.dp, height = 66.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (thumb != null && !thumb!!.isRecycled) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = "مصغرة صفحة ${pageIndex + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = if (isBlankExtra) "بيانية" else "${pageIndex + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isBlankExtra) TvFocusCyan else Color.DarkGray
                )
            }
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(topStart = 6.dp),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Text(
                    text = "${pageIndex + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}
