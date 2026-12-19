package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.data.DeviceProfile

val LocalDeviceProfile = staticCompositionLocalOf {
    DeviceProfile(
        isProjectorOrTv = false,
        isLowRam = false,
        totalRamMb = 4096,
        availableRamMb = 2048,
        maxRenderWidthPx = 1800,
        detectionReason = "Phone default",
        modelLabel = "Android"
    )
}

private val PdfProDarkColorScheme = darkColorScheme(
    primary = BrandBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF172554),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = HeroEmeraldEnd,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF064E3B),
    onSecondaryContainer = Color(0xFFD1FAE5),
    tertiary = TvFocusCyan,
    onTertiary = Color(0xFF082F49),
    background = NavyBackground,
    onBackground = TextPrimary,
    surface = NavySurface,
    onSurface = TextPrimary,
    surfaceVariant = NavySurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = NavyBorder,
    outlineVariant = NavyBorderHighlight,
    error = StatusRed,
    onError = Color.White
)

private val PdfProShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

fun cardBorder(focused: Boolean): BorderStroke =
    if (focused) BorderStroke(2.5.dp, TvFocusCyan)
    else BorderStroke(1.dp, NavyBorder)

@Composable
fun PdfProTheme(
    deviceProfile: DeviceProfile,
    forceLtr: Boolean = false,
    content: @Composable () -> Unit
) {
    val direction = if (forceLtr) LayoutDirection.Ltr else LayoutDirection.Rtl
    CompositionLocalProvider(
        LocalDeviceProfile provides deviceProfile,
        LocalLayoutDirection provides direction
    ) {
        MaterialTheme(
            colorScheme = PdfProDarkColorScheme,
            typography = buildAppTypography(deviceProfile.isProjectorOrTv),
            shapes = PdfProShapes,
            content = content
        )
    }
}
