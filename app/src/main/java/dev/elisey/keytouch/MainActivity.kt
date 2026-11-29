package dev.elisey.keytouch

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        status = TextView(this).apply { textSize = 18f }
        root.addView(status)

        val info = TextView(this).apply {
            textSize = 14f
            setPadding(0, pad, 0, pad)
            text = "1. Open the app info (button below), tap the three dots and choose \"Allow restricted settings\".\n" +
                "2. Open the accessibility settings, find KeyTouch and switch it on.\n" +
                "3. In the battery settings set KeyTouch to \"no restrictions\".\n\n" +
                "Keys (only while Standoff 2 is open):\n" +
                "W A S D - joystick\n" +
                "F - fire (hold), T - aim (hold)\n" +
                "Space - jump, Left Ctrl - crouch\n" +
                "G - drop item, B - shop\n" +
                "Tab - stats, V - microphone, Enter - chat\n" +
                "1 - primary weapon (swipe down), 2 - secondary (swipe right), 3 - knife (swipe left), 5 - bomb (swipe up)\n" +
                "4 - next grenade (swipes clockwise, starting right)\n" +
                "Shift - quiet walk (without Shift the character runs)\n" +
                "Mouse: move = look, left button = fire, right button = aim\n" +
                "Left Alt - switch the mouse between look (hidden cursor) and free (visible cursor)\n" +
                "F1 - turn the mapping on / off\n" +
                "F2 - work in every app (for testing), F3 - show every pressed key\n\n" +
                "One key = one touch. There are no macros and no aiming help."
        }
        root.addView(info)

        root.addView(Button(this).apply {
            text = "App info (restricted settings)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        })
        root.addView(Button(this).apply {
            text = "Accessibility settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "Test touches (starts in 5 s)"
            setOnClickListener {
                val svc = KeyTouchService.instance
                if (svc == null) {
                    android.widget.Toast.makeText(this@MainActivity, "Service is off", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    svc.selfTest()
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Battery settings"
            setOnClickListener { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("$packageName/") == true
        status.text = if (enabled) "Service: ON" else "Service: OFF"
    }
}
