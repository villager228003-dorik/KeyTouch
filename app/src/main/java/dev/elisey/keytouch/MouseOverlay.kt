package dev.elisey.keytouch

import android.content.Context
import android.view.MotionEvent
import android.view.View

/**
 * A transparent full-screen window. While it has focus it can capture the mouse pointer:
 * the cursor is hidden and the mouse sends relative movement (mouse look).
 */
class MouseOverlay(ctx: Context, private val onEvent: (MotionEvent) -> Unit) : View(ctx) {

    private var wantCapture = false

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCapturedPointerEvent(event: MotionEvent): Boolean {
        onEvent(event)
        return true
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && wantCapture) requestPointerCapture()
    }

    fun capture(on: Boolean) {
        wantCapture = on
        if (on) {
            requestFocus()
            if (hasWindowFocus()) requestPointerCapture()
        } else {
            releasePointerCapture()
        }
    }
}
