package com.example.ui.viewer

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*

/**
 * Phase 6.6: Complete Classroom Projector Remote Control Key Mapper.
 * Supports:
 * - Left/Right (auto-mirrored for Arabic RTL textbooks)
 * - Up/Down (pans when zoomed > 1.02x, otherwise flips Prev/Next page!)
 * - 0..9 Number Pad / IR Remote Digits -> direct page number buffer
 * - CH+ / CH- & PageUp / PageDown -> Prev / Next page
 * - Volume +/- -> configurable (Zoom or Page flip)
 * - OK short press -> toggle HUD; OK long press -> open Quick Tools (Pen, Laser, FX-991, Search)
 * - Menu single press -> Annotation Dock; Menu double press (<450ms) -> Blackout Screen!
 */
object ViewerKeyHandler {

    data class Callbacks(
        val isRtlReading: Boolean,
        val zoomScale: Float,
        val volumeControlsZoom: Boolean = false,
        val lastMenuDownAtMillis: Long,
        val onUpdateMenuDownAt: (Long) -> Unit,
        val onAppendDigit: (Char) -> Unit,
        val onConfirmDigitJumpIfPending: () -> Boolean,
        val onNextPage: () -> Unit,
        val onPrevPage: () -> Unit,
        val onPanBy: (Offset) -> Unit,
        val onZoomIn: () -> Unit,
        val onZoomOut: () -> Unit,
        val onToggleControls: () -> Unit,
        val onOpenQuickToolsMenu: () -> Unit,
        val onToggleAnnotationDock: () -> Unit,
        val onToggleBlackout: () -> Unit
    )

    fun handleKeyEvent(ev: KeyEvent, cb: Callbacks): Boolean {
        if (ev.type != KeyEventType.KeyDown) return false

        // 1. Check 0..9 remote numeric keypad for instant page jumping
        digitFromKey(ev.key)?.let { digit ->
            cb.onAppendDigit(digit)
            return true
        }

        // 2. Long-press OK / Center opens Quick Tools Menu
        val repeat = ev.nativeKeyEvent.repeatCount
        if ((ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter) && repeat == 1) {
            cb.onOpenQuickToolsMenu()
            return true
        }
        if (repeat > 0 && (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.Menu)) {
            return true
        }

        val nativeCode = ev.nativeKeyEvent.keyCode
        if (nativeCode == AndroidKeyEvent.KEYCODE_CHANNEL_UP) {
            cb.onPrevPage()
            return true
        }
        if (nativeCode == AndroidKeyEvent.KEYCODE_CHANNEL_DOWN) {
            cb.onNextPage()
            return true
        }

        return when (ev.key) {
            Key.DirectionRight -> {
                if (cb.isRtlReading) cb.onPrevPage() else cb.onNextPage()
                true
            }
            Key.DirectionLeft -> {
                if (cb.isRtlReading) cb.onNextPage() else cb.onPrevPage()
                true
            }
            Key.DirectionUp -> {
                if (cb.zoomScale > 1.02f) cb.onPanBy(Offset(0f, 72f)) else cb.onPrevPage()
                true
            }
            Key.DirectionDown -> {
                if (cb.zoomScale > 1.02f) cb.onPanBy(Offset(0f, -72f)) else cb.onNextPage()
                true
            }
            Key.PageUp -> {
                cb.onPrevPage()
                true
            }
            Key.PageDown -> {
                cb.onNextPage()
                true
            }
            Key.VolumeUp -> {
                if (cb.volumeControlsZoom) cb.onZoomIn() else cb.onPrevPage()
                true
            }
            Key.VolumeDown -> {
                if (cb.volumeControlsZoom) cb.onZoomOut() else cb.onNextPage()
                true
            }
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                if (!cb.onConfirmDigitJumpIfPending()) {
                    cb.onToggleControls()
                }
                true
            }
            Key.Menu -> {
                val now = System.currentTimeMillis()
                if (now - cb.lastMenuDownAtMillis in 40L..450L) {
                    cb.onUpdateMenuDownAt(0L)
                    cb.onToggleBlackout()
                } else {
                    cb.onUpdateMenuDownAt(now)
                    cb.onToggleAnnotationDock()
                }
                true
            }
            else -> false
        }
    }

    private fun digitFromKey(key: Key): Char? = when (key) {
        Key.Zero, Key.NumPad0 -> '0'
        Key.One, Key.NumPad1 -> '1'
        Key.Two, Key.NumPad2 -> '2'
        Key.Three, Key.NumPad3 -> '3'
        Key.Four, Key.NumPad4 -> '4'
        Key.Five, Key.NumPad5 -> '5'
        Key.Six, Key.NumPad6 -> '6'
        Key.Seven, Key.NumPad7 -> '7'
        Key.Eight, Key.NumPad8 -> '8'
        Key.Nine, Key.NumPad9 -> '9'
        else -> null
    }
}
