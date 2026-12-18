package com.dokar.sonner.test

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.test.core.app.ActivityScenario
import com.dokar.sonner.Toaster
import com.dokar.sonner.ToasterState
import com.dokar.sonner.rememberToasterState
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration

class ToasterPopupTest {
    @Test
    fun removalDuringRecompositionCancelsPress() = withPopup {
        send(MotionEvent.ACTION_DOWN)
        expect("press")
        scenario.onActivity {
            index++
            visible = false
        }
        expect("cancel")
    }

    @Test
    fun dismissingLastToastCancelsPress() = withPopup {
        send(MotionEvent.ACTION_DOWN)
        expect("press")
        scenario.onActivity { state.dismissAll() }
        expect("cancel")
    }

    @Test
    fun cancellationEndsPressBeforeNextTap() = withPopup {
        send(MotionEvent.ACTION_DOWN)
        expect("press")
        scenario.onActivity {
            dispatch(MotionEvent.ACTION_CANCEL)
            dispatch(MotionEvent.ACTION_DOWN)
        }
        expect("cancel")
        expect("press")
        send(MotionEvent.ACTION_UP)
        expect("tap")
    }

    @Test
    fun cancelledPressDoesNotBecomeLongPress() = withPopup {
        send(MotionEvent.ACTION_DOWN)
        expect("press")
        send(MotionEvent.ACTION_CANCEL)
        expect("cancel")
    }

    private fun withPopup(test: Fixture.() -> Unit) {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            Fixture(scenario).apply {
                show()
                expect("ready")
                test()
            }
        }
    }

    private class Fixture(val scenario: ActivityScenario<ComponentActivity>) {
        lateinit var state: ToasterState
        var visible by mutableStateOf(true)
        var index by mutableIntStateOf(0)
        private val events = LinkedBlockingQueue<String>()
        private lateinit var popup: View
        private var downTime = 0L

        fun show() = scenario.onActivity { activity ->
            activity.setContent {
                // Reading the same state in measure and in the slot leaves a pending
                // composition when removing the popup triggers cancellation (#83).
                SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
                    val measured = index
                    val child = subcompose(Unit) {
                        BasicText("$measured / $index")
                    }.single().measure(constraints)
                    layout(child.width, child.height) { child.place(0, 0) }
                }
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            events.add("press")
                            if (!tryAwaitRelease()) events.add("cancel")
                        },
                        onLongPress = { events.add("long press") },
                        onTap = { events.add("tap") },
                    )
                })
                val toaster = rememberToasterState()
                LaunchedEffect(toaster) {
                    state = toaster
                    toaster.show("Test", duration = Duration.INFINITE)
                }
                if (visible) {
                    Toaster(
                        state = toaster,
                        exitTransitionDuration = 0,
                        messageSlot = {
                            val view = LocalView.current
                            BasicText("Test", Modifier.onGloballyPositioned {
                                if (!::popup.isInitialized) {
                                    popup = view
                                    events.add("ready")
                                }
                            })
                        },
                    )
                }
            }
        }

        fun expect(event: String) {
            assertEquals(event, events.poll(5, TimeUnit.SECONDS))
        }

        fun send(action: Int) = scenario.onActivity { dispatch(action) }

        fun dispatch(action: Int) {
            val now = SystemClock.uptimeMillis()
            if (action == MotionEvent.ACTION_DOWN) downTime = now
            val event = MotionEvent.obtain(downTime, now, action, popup.width / 2f, popup.height / 3f, 0)
            try {
                popup.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
    }
}
