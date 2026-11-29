package dev.elisey.keytouch

/**
 * Layout of the on-screen buttons of the game. Every position is a fraction of the screen
 * (x of the width, y of the height), so it works on any resolution.
 * Edit the numbers to match your own layout.
 */
object Profile {
    const val PACKAGE = "com.axlebolt.standoff2"

    class P(val x: Float, val y: Float)

    val joystick = P(0.12f, 0.70f)
    const val JOY_RADIUS = 0.16f      // run: the finger goes to the edge of the stick ring (of the screen height)
    const val JOY_WALK = 0.07f        // quiet walk while Shift is held

    val fire = P(0.82f, 0.73f)
    val aim = P(0.70f, 0.78f)
    val jump = P(0.95f, 0.64f)
    val crouch = P(0.92f, 0.90f)
    val drop = P(0.97f, 0.45f)
    val shop = P(0.29f, 0.65f)
    val stats = P(0.07f, 0.96f)
    val mic = P(0.14f, 0.96f)
    val chat = P(0.21f, 0.96f)

    // zones that are used with swipes
    val weaponZone = P(0.895f, 0.165f)
    val grenadeZone = P(0.94f, 0.30f)
    const val SWIPE_HALF = 0.06f      // half of a swipe, of the screen height

    // the free area of the screen where the finger "looks around" (mouse look)
    val camZone = P(0.60f, 0.40f)
    const val CAM_HALF_X = 0.16f      // of the screen width
    const val CAM_HALF_Y = 0.20f      // of the screen height
    const val MOUSE_SENS = 1.0f       // finger pixels per mouse count
}
