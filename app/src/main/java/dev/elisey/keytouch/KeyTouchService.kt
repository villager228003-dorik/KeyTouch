package dev.elisey.keytouch

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One key = one touch. Joystick keys hold a finger, other keys tap or swipe a zone.
 * The mouse looks around (a finger in the camera zone) and its buttons hold fire and aim.
 * Left Alt switches the mouse between "look" (hidden, locked cursor) and "free" (visible cursor).
 * F1 switches the mapping on and off. It only works while the game is in the foreground.
 */
class KeyTouchService : AccessibilityService() {

    companion object {
        var instance: KeyTouchService? = null
    }

    private lateinit var engine: TouchEngine
    private val handler = Handler(Looper.getMainLooper())
    private var anyApp = false          // F2: work in every app (for testing)
    private var debug = false           // F3: show every pressed key in a small message
    private var lastToast: Toast? = null
    private var mappingOn = true
    private var currentPackage = ""
    private val heldKeys = HashSet<Int>()
    private var shiftHeld = false
    private var grenadeStep = 0

    // mouse
    private var overlay: MouseOverlay? = null
    private var lookMode = true
    private var camDown = false
    private var camX = 0f
    private var camY = 0f
    private var camBlockedUntil = 0L
    private var leftDown = false
    private var rightDown = false
    private val camIdle = Runnable { releaseCamera() }

    override fun onServiceConnected() {
        instance = this
        engine = TouchEngine(this)
        toast("KeyTouch ready. F1 on/off, F2 any app, F3 key messages, Left Alt = mouse look / free")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        hideOverlay()
        instance = null
        return super.onUnbind(intent)
    }

    /** Sends touches without a keyboard: joystick, swipes of the weapon and grenade zones, taps. */
    fun selfTest() {
        toast("Test starts in 5 s: switch to another app now")
        handler.postDelayed({
            val (w, hh) = size()
            val cx = Profile.joystick.x * w
            val cy = Profile.joystick.y * hh
            engine.hold("test", cx, cy, cx + Profile.JOY_RADIUS * hh, cy)
        }, 5000)
        handler.postDelayed({ engine.release("test") }, 6500)
        handler.postDelayed({ swipeZone(Profile.weaponZone, 1) }, 7200)
        handler.postDelayed({ swipeZone(Profile.weaponZone, 0) }, 8000)
        handler.postDelayed({ swipeZone(Profile.weaponZone, 2) }, 8800)
        handler.postDelayed({ swipeZone(Profile.weaponZone, 3) }, 9600)
        handler.postDelayed({ swipeZone(Profile.grenadeZone, 0) }, 10400)
        handler.postDelayed({ swipeZone(Profile.grenadeZone, 1) }, 11200)
        handler.postDelayed({ tapAt(Profile.jump) }, 12000)
        handler.postDelayed({ tapAt(Profile.crouch) }, 12600)
        handler.postDelayed({ toast("Test finished") }, 13500)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            // the notification shade, the keyboard and the system windows do not change the "game" state
            if (pkg.startsWith("com.android.systemui") || pkg == "android") return
            if (pkg == packageName) return // our own overlay window
            currentPackage = pkg
            if (pkg != Profile.PACKAGE) {
                heldKeys.clear()
                shiftHeld = false
                if (::engine.isInitialized) engine.stopAll()
            }
            refreshOverlay()
        }
    }

    override fun onInterrupt() {
        if (::engine.isInitialized) engine.stopAll()
    }

    // ----- helpers -----
    private fun size(): Pair<Float, Float> {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        return Pair(dm.widthPixels.toFloat(), dm.heightPixels.toFloat())
    }

    private fun px(p: Profile.P): Pair<Float, Float> {
        val (w, h) = size()
        return Pair(p.x * w, p.y * h)
    }

    private fun toast(text: String) {
        lastToast?.cancel()
        lastToast = Toast.makeText(this, text, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun mappingActive() = mappingOn && (anyApp || currentPackage == Profile.PACKAGE)

    private fun tapAt(p: Profile.P) {
        val (x, y) = px(p)
        engine.tap(x, y)
    }

    private fun holdAt(id: String, p: Profile.P, down: Boolean) {
        if (down) {
            val (x, y) = px(p)
            engine.hold(id, x, y, x, y)
        } else {
            engine.release(id)
        }
    }

    // direction: 0 = right, 1 = down, 2 = left, 3 = up
    private fun swipeZone(zone: Profile.P, direction: Int) {
        val (w, h) = size()
        val cx = zone.x * w
        val cy = zone.y * h
        val d = Profile.SWIPE_HALF * h
        when (direction) {
            0 -> engine.swipe(cx - d, cy, cx + d, cy)
            1 -> engine.swipe(cx, cy - d, cx, cy + d)
            2 -> engine.swipe(cx + d, cy, cx - d, cy)
            else -> engine.swipe(cx, cy + d, cx, cy - d)
        }
    }

    private fun updateJoystick() {
        var dx = 0f
        var dy = 0f
        if (KeyEvent.KEYCODE_D in heldKeys) dx += 1f
        if (KeyEvent.KEYCODE_A in heldKeys) dx -= 1f
        if (KeyEvent.KEYCODE_S in heldKeys) dy += 1f
        if (KeyEvent.KEYCODE_W in heldKeys) dy -= 1f
        if (dx == 0f && dy == 0f) {
            engine.release("joy")
            return
        }
        val len = sqrt(dx * dx + dy * dy)
        val (w, h) = size()
        val cx = Profile.joystick.x * w
        val cy = Profile.joystick.y * h
        // Shift = quiet walk (finger close to the centre), no Shift = run (finger at the edge)
        val r = (if (shiftHeld) Profile.JOY_WALK else Profile.JOY_RADIUS) * h
        engine.hold("joy", cx, cy, cx + dx / len * r, cy + dy / len * r)
    }

    // ----- mouse -----
    private fun overlayParams(look: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!look) {
            // free mode: the window does not take focus or touches, mouse clicks reach the game
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
    }

    private fun refreshOverlay() {
        if (mappingActive()) showOverlay() else hideOverlay()
    }

    private fun showOverlay() {
        if (overlay != null) return
        val v = MouseOverlay(this) { onMouse(it) }
        overlay = v
        lookMode = true
        (getSystemService(WINDOW_SERVICE) as WindowManager).addView(v, overlayParams(true))
        v.post { v.capture(true) }
    }

    private fun hideOverlay() {
        val v = overlay ?: return
        v.capture(false)
        try {
            (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(v)
        } catch (e: Exception) {
        }
        overlay = null
        releaseMouseFingers()
    }

    private fun setLook(on: Boolean) {
        val v = overlay ?: return
        lookMode = on
        releaseMouseFingers()
        (getSystemService(WINDOW_SERVICE) as WindowManager).updateViewLayout(v, overlayParams(on))
        v.capture(on)
        toast(if (on) "Mouse: LOOK (cursor hidden)" else "Mouse: FREE (cursor visible)")
    }

    private fun releaseMouseFingers() {
        handler.removeCallbacks(camIdle)
        releaseCamera()
        if (leftDown) engine.release("fire")
        if (rightDown) engine.release("aim")
        leftDown = false
        rightDown = false
    }

    private fun releaseCamera() {
        if (camDown) {
            engine.release("cam")
            camDown = false
            camBlockedUntil = System.currentTimeMillis() + 70 // let the lift happen before a new touch
        }
    }

    private fun moveCamera(dx: Float, dy: Float) {
        if (System.currentTimeMillis() < camBlockedUntil) return
        val (w, h) = size()
        val cx = Profile.camZone.x * w
        val cy = Profile.camZone.y * h
        if (!camDown) {
            camDown = true
            camX = cx
            camY = cy
            engine.hold("cam", cx, cy, cx, cy)
        }
        camX += dx * Profile.MOUSE_SENS
        camY += dy * Profile.MOUSE_SENS
        // near the edge of the zone: lift the finger, the next movement starts again from the centre
        if (abs(camX - cx) > Profile.CAM_HALF_X * w || abs(camY - cy) > Profile.CAM_HALF_Y * h) {
            releaseCamera()
            return
        }
        engine.hold("cam", cx, cy, camX, camY)
        handler.removeCallbacks(camIdle)
        handler.postDelayed(camIdle, 250)
    }

    private fun onMouse(e: MotionEvent) {
        if (!mappingActive() || !lookMode) return
        val relative = (e.source and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE
        val rx = if (relative) e.x else e.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
        val ry = if (relative) e.y else e.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
        if (rx != 0f || ry != 0f) moveCamera(rx, ry)

        val left = (e.buttonState and MotionEvent.BUTTON_PRIMARY) != 0
        val right = (e.buttonState and MotionEvent.BUTTON_SECONDARY) != 0
        if (left != leftDown) {
            leftDown = left
            holdAt("fire", Profile.fire, left)
        }
        if (right != rightDown) {
            rightDown = right
            holdAt("aim", Profile.aim, right)
        }
    }

    // ----- keys -----
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!::engine.isInitialized) return false
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val first = down && event.repeatCount == 0

        if (debug && first) {
            toast("key=${KeyEvent.keyCodeToString(code)}  app=$currentPackage  map=${if (mappingOn) "ON" else "OFF"}  any=${if (anyApp) "ON" else "OFF"}")
        }

        if (code == KeyEvent.KEYCODE_F2) {
            if (first) {
                anyApp = !anyApp
                refreshOverlay()
                toast(if (anyApp) "Any app: ON" else "Any app: OFF (only Standoff 2)")
            }
            return true
        }
        if (code == KeyEvent.KEYCODE_F3) {
            if (first) {
                debug = !debug
                toast(if (debug) "Key messages: ON" else "Key messages: OFF")
            }
            return true
        }
        if (code == KeyEvent.KEYCODE_F1) {
            if (first) {
                mappingOn = !mappingOn
                if (!mappingOn) {
                    heldKeys.clear()
                    shiftHeld = false
                    engine.stopAll()
                }
                refreshOverlay()
                toast(if (mappingOn) "KeyTouch ON" else "KeyTouch OFF")
            }
            return true
        }
        if (!mappingActive()) return false

        when (code) {
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D -> {
                if (down) heldKeys.add(code) else heldKeys.remove(code)
                updateJoystick()
            }
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                val now = down
                if (now != shiftHeld) {
                    shiftHeld = now
                    updateJoystick()
                }
            }
            KeyEvent.KEYCODE_ALT_LEFT -> if (first) setLook(!lookMode)

            KeyEvent.KEYCODE_F -> if (down && event.repeatCount == 0 || !down) holdAt("fire", Profile.fire, down)
            KeyEvent.KEYCODE_T -> if (down && event.repeatCount == 0 || !down) holdAt("aim", Profile.aim, down)

            KeyEvent.KEYCODE_SPACE -> if (first) tapAt(Profile.jump)
            KeyEvent.KEYCODE_CTRL_LEFT -> if (first) tapAt(Profile.crouch)
            KeyEvent.KEYCODE_G -> if (first) tapAt(Profile.drop)
            KeyEvent.KEYCODE_B -> if (first) tapAt(Profile.shop)
            KeyEvent.KEYCODE_TAB -> if (first) tapAt(Profile.stats)
            KeyEvent.KEYCODE_V -> if (first) tapAt(Profile.mic)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (first) tapAt(Profile.chat)

            // weapon zone: 1 = swipe down (primary), 2 = right (secondary), 3 = left (knife), 5 = up (bomb)
            KeyEvent.KEYCODE_1 -> if (first) swipeZone(Profile.weaponZone, 1)
            KeyEvent.KEYCODE_2 -> if (first) swipeZone(Profile.weaponZone, 0)
            KeyEvent.KEYCODE_3 -> if (first) swipeZone(Profile.weaponZone, 2)
            KeyEvent.KEYCODE_5 -> if (first) swipeZone(Profile.weaponZone, 3)

            // grenades: each press swipes the next direction clockwise, starting with right
            KeyEvent.KEYCODE_4 -> if (first) {
                swipeZone(Profile.grenadeZone, grenadeStep)
                grenadeStep = (grenadeStep + 1) % 4
            }

            else -> return false
        }
        return true
    }
}
