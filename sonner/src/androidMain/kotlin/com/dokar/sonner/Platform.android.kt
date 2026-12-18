package com.dokar.sonner

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

internal actual fun currentNanoTime(): Long = System.nanoTime()

internal actual val CloseButtonSize: Dp = 24.dp

@OptIn(ExperimentalComposeUiApi::class)
@SuppressLint("ClickableViewAccessibility")
@Composable
internal actual fun ToasterPopup(
    alignment: Alignment,
    modifier: Modifier,
    offset: IntOffset,
    content: @Composable () -> Unit,
) {
    val backView = LocalView.current

    Popup(
        alignment = alignment,
        properties = PopupProperties(excludeFromSystemGesture = false),
    ) {
        val innerView = LocalView.current
        val cancellation = remember(backView) { PendingCancellation(backView) }

        var contentBounds by remember { mutableStateOf(Rect.Zero) }

        Box(
            modifier = Modifier
                // This prevents the layout jump when the content size is changed
                // Reason: windowManager.updateViewLayout() will animate the view position
                .fillMaxSize()
                .pointerInteropFilter {
                    if (it.actionMasked == MotionEvent.ACTION_DOWN) {
                        cancellation.flush()
                        if (contentBounds.contains(Offset(it.x, it.y))) {
                            return@pointerInteropFilter false
                        }
                    }

                    val outerLocation = intArrayOf(0, 0)
                    val innerLocation = intArrayOf(0, 0)
                    backView.getLocationOnScreen(outerLocation)
                    innerView.getLocationOnScreen(innerLocation)
                    val offsetX = innerLocation[0] - outerLocation[0]
                    val offsetY = innerLocation[1] - outerLocation[1]

                    it.offsetLocation(offsetX.toFloat(), offsetY.toFloat())

                    if (it.actionMasked == MotionEvent.ACTION_CANCEL) {
                        cancellation.schedule(it)
                    } else {
                        backView.dispatchTouchEvent(it)
                    }
                }
                .offset { offset },
            contentAlignment = alignment,
        ) {
            Box(modifier = Modifier.onGloballyPositioned {
                contentBounds = Rect(offset = it.positionInRoot(), size = it.size.toSize())
            }) {
                content()
            }
        }
    }
}

// Removing the popup can cancel a press while Compose is applying changes. Dispatching
// synchronously then can re-enter measurement with a pending composition (#83).
private class PendingCancellation(private val view: View) : Runnable {
    private var pending: MotionEvent? = null

    fun schedule(event: MotionEvent): Boolean {
        val handler = view.handler ?: return false
        if (pending != null) return true
        pending = MotionEvent.obtain(event)
        // Run after this dispatch, before queued input or a long-press timeout.
        if (handler.postAtFrontOfQueue(this)) return true
        pending?.recycle()
        pending = null
        return false
    }

    // A second down can arrive in the same input batch before the handler runs.
    fun flush() {
        if (pending == null) return
        view.removeCallbacks(this)
        run()
    }

    override fun run() {
        val event = pending ?: return
        pending = null
        try {
            if (view.isAttachedToWindow) view.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
