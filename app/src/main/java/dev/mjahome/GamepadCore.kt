package dev.mjahome

/**
 * Pure rules for the web gamepad relay: which buttons exist and where their touch lands on the
 * game phone's screen, as fractions of width/height.
 *
 * The coordinates follow PPSSPP's default on-screen touch layout in landscape (D-pad left,
 * △○□✕ right, L/R at the top corners), which is the layout this relay was built for. A tap is
 * the only input a normal app can inject into another app (see GamepadService), so touch-only
 * games and emulators with touch controls are the target.
 *
 * Nothing here touches Android, so GamepadCoreTest runs it on a plain JVM.
 */
object GamepadCore {
    /** Button id (as sent by the web gamepad page) to the tap point, as (x, y) fractions. */
    val POINTS: Map<String, Pair<Float, Float>> = mapOf(
        "up" to (0.135f to 0.645f),
        "down" to (0.135f to 0.745f),
        "left" to (0.085f to 0.695f),
        "right" to (0.185f to 0.695f),
        "triangle" to (0.875f to 0.575f),
        "circle" to (0.925f to 0.625f),
        "square" to (0.825f to 0.625f),
        "cross" to (0.875f to 0.675f),
        "l" to (0.070f to 0.140f),
        "r" to (0.930f to 0.140f),
        "select" to (0.420f to 0.880f),
        "start" to (0.580f to 0.880f),
    )

    /** The tap point for [button], or null when the name is not a gamepad button. */
    fun point(button: String?): Pair<Float, Float>? = button?.let { POINTS[it.trim().lowercase()] }

    fun isValidPoint(x: Float, y: Float): Boolean =
        x.isFinite() && y.isFinite() && x in 0f..1f && y in 0f..1f
}
