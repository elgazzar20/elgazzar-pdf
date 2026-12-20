package com.example.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.math.calculator.Fx991CalculatorSheet

/**
 * Delegates directly to the full 10-Mode FX-991EX ClassWiz Scientific Calculator Sheet.
 */
@Composable
fun MiniCalculatorOverlay(
    onStampResult: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Fx991CalculatorSheet(
        onStampResult = onStampResult,
        onClose = onClose,
        modifier = modifier
    )
}
