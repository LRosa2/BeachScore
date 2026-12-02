package ch.beachscore.app.input

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 3.6.0: one button for both teams, counted presses. */
class OneButtonTest {

    @Test
    fun `two presses Blue, three Red, anything else nothing`() {
        assertNull(OneButton.actionFor(0))
        assertNull(OneButton.actionFor(1), "a stray press never scores")
        assertEquals(RemoteAction.BLUE_POINT, OneButton.actionFor(2))
        assertEquals(RemoteAction.RED_POINT, OneButton.actionFor(3))
        assertNull(OneButton.actionFor(4))
        assertNull(OneButton.actionFor(7))
    }

    @Test
    fun `gap range, step and default`() {
        assertEquals(400L, OneButton.MIN_GAP_MS)
        assertEquals(2000L, OneButton.MAX_GAP_MS)
        assertEquals(100L, OneButton.STEP_GAP_MS)
        assertEquals(1000L, OneButton.DEFAULT_GAP_MS)
    }

    @Test
    fun `values from disk are clamped and snapped to the step`() {
        assertEquals(400L, OneButton.sanitizeGap(0))
        assertEquals(2000L, OneButton.sanitizeGap(9000))
        assertEquals(700L, OneButton.sanitizeGap(749))
        assertEquals(800L, OneButton.sanitizeGap(750))
        assertEquals(1000L, OneButton.sanitizeGap(1000))
    }

    @Test
    fun `the one button key is stored like the others and leaves other actions`() {
        val keys = RemoteKeys()
            .assign(RemoteAction.BLUE_POINT, 66)
            .assign(RemoteAction.ONE_BUTTON, 66)
        assertEquals(RemoteAction.ONE_BUTTON, keys.actionFor(66))
        assertEquals(emptyList<Int>(), keys.keysFor(RemoteAction.BLUE_POINT))
        assertEquals(keys, RemoteKeys.decode(keys.encode()))
        assertEquals("66=ONE_BUTTON", keys.encode())
    }
}
