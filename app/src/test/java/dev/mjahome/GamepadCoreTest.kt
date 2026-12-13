package dev.mjahome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadCoreTest {
    @Test fun everyWebButtonHasAnInScreenPoint() {
        val buttons = listOf(
            "up", "down", "left", "right",
            "triangle", "circle", "square", "cross",
            "l", "r", "select", "start",
        )
        assertEquals(buttons.toSet(), GamepadCore.POINTS.keys)
        for ((button, point) in GamepadCore.POINTS) {
            assertTrue("$button x in screen", GamepadCore.isValidPoint(point.first, point.second))
            assertNotNull(button, GamepadCore.point(button))
        }
    }

    @Test fun faceButtonsTapDifferentSpots() {
        val face = listOf("triangle", "circle", "square", "cross").map { GamepadCore.point(it) }
        assertEquals(face.size, face.toSet().size)
        val dpad = listOf("up", "down", "left", "right").map { GamepadCore.point(it) }
        assertEquals(dpad.size, dpad.toSet().size)
    }

    @Test fun namesAreTrimmedAndCaseInsensitive() {
        assertEquals(GamepadCore.point("cross"), GamepadCore.point(" Cross "))
        assertEquals(GamepadCore.point("l"), GamepadCore.point("L"))
    }

    @Test fun unknownNamesAndBadPointsAreRejected() {
        assertNull(GamepadCore.point("turbo"))
        assertNull(GamepadCore.point(""))
        assertNull(GamepadCore.point(null))
        assertFalse(GamepadCore.isValidPoint(-0.1f, 0.5f))
        assertFalse(GamepadCore.isValidPoint(0.5f, 1.1f))
        assertFalse(GamepadCore.isValidPoint(Float.NaN, 0.5f))
        assertTrue(GamepadCore.isValidPoint(0f, 1f))
    }
}
