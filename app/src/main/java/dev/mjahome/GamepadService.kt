package dev.mjahome

import android.accessibilityservice.AccessibilityService
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.GestureDescription

/**
 * Turns presses from the web gamepad page (served by this phone, opened on a second phone) into
 * taps on this phone's screen, so a game running here — mirrored to a TV by Cast — can be played
 * with the second phone as the controller.
 *
 * Off until the user enables it in Android's Accessibility settings (see res/xml/gamepad_accessibility.xml).
 * It requests no window content and reads no screen text: it only ever dispatches the taps that
 * Dashboard's /api/gamepad endpoint hands it. Coordinate mapping lives in GamepadCore.
 */
class GamepadService : AccessibilityService() {
    companion object {
        @Volatile var instance: GamepadService? = null
            private set
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Taps only: no events are consumed or inspected.
    }

    override fun onInterrupt() {}

    /** One short tap at ([x] × width, [y] × height), fractions in 0..1. */
    fun tap(x: Float, y: Float) {
        val metrics = resources.displayMetrics
        val path = Path().apply { moveTo(x * metrics.widthPixels, y * metrics.heightPixels) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 70)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }
}
