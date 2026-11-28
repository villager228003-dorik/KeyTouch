package dev.elisey.keytouch

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper

/**
 * Keeps fingers "pressed" (holds) and sends one-shot taps / swipes.
 *
 * Android cancels a running gesture when a new one is sent, unless the new one continues it.
 * So every segment contains ALL fingers: held ones continue their stroke, one-shots are added.
 */
class TouchEngine(private val svc: AccessibilityService) {

    private class Hold(var x: Float, var y: Float, var tx: Float, var ty: Float) {
        var stroke: StrokeDescription? = null
        var releasing = false
        var lastSegment = false
    }

    private class Shot(val path: Path, val ms: Long)

    private val holds = LinkedHashMap<String, Hold>()
    private val shots = ArrayDeque<Shot>()
    private var busy = false
    private val handler = Handler(Looper.getMainLooper())

    private val seg = 40L

    /** Press (or move) a finger. The start point is only used when the finger is new. */
    fun hold(id: String, sx: Float, sy: Float, tx: Float, ty: Float) {
        val h = holds[id]
        if (h == null || h.releasing) {
            holds[id] = Hold(sx, sy, tx, ty)
        } else {
            h.tx = tx
            h.ty = ty
        }
        pump()
    }

    fun release(id: String) {
        holds[id]?.releasing = true
        pump()
    }

    fun tap(x: Float, y: Float) {
        val p = Path().apply { moveTo(x, y) }
        shots.addLast(Shot(p, 50))
        pump()
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val p = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        shots.addLast(Shot(p, 120))
        pump()
    }

    fun stopAll() {
        for (h in holds.values) h.releasing = true
        shots.clear()
        pump()
    }

    private fun pump() {
        if (!busy) dispatchNext()
    }

    private fun dispatchNext() {
        if (holds.isEmpty() && shots.isEmpty()) {
            busy = false
            return
        }
        val builder = GestureDescription.Builder()
        val max = GestureDescription.getMaxStrokeCount()
        var n = 0
        val sent = ArrayList<Hold>()

        for (h in holds.values) {
            if (n >= max) break
            val p = Path().apply {
                moveTo(h.x, h.y)
                if (h.tx != h.x || h.ty != h.y) lineTo(h.tx, h.ty)
            }
            val cont = !h.releasing
            val prev = h.stroke
            val stroke = try {
                if (prev == null) StrokeDescription(p, 0, seg, cont) else prev.continueStroke(p, 0, seg, cont)
            } catch (e: Exception) {
                StrokeDescription(p, 0, seg, cont)
            }
            h.stroke = if (cont) stroke else null
            h.lastSegment = !cont
            builder.addStroke(stroke)
            sent.add(h)
            n++
        }
        while (shots.isNotEmpty() && n < max) {
            val s = shots.removeFirst()
            builder.addStroke(StrokeDescription(s.path, 0, s.ms, false))
            n++
        }
        if (n == 0) {
            busy = false
            return
        }

        val ok = svc.dispatchGesture(builder.build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) {
                for (h in sent) {
                    h.x = h.tx
                    h.y = h.ty
                }
                holds.entries.removeAll { it.value.lastSegment }
                busy = false
                dispatchNext()
            }

            override fun onCancelled(gestureDescription: GestureDescription) {
                // broken touches: forget the strokes, fingers that were released are gone
                holds.entries.removeAll { it.value.lastSegment }
                for (h in holds.values) {
                    h.stroke = null
                    h.x = h.tx
                    h.y = h.ty
                }
                busy = false
                handler.postDelayed({ if (!busy) dispatchNext() }, 30)
            }
        }, handler)

        busy = ok
        if (!ok) {
            for (h in holds.values) h.stroke = null
            handler.postDelayed({ if (!busy) dispatchNext() }, 50)
        }
    }
}
