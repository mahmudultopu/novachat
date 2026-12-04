package app.novachat.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PinsTest {
    private fun msg(id: String, pinnedAt: Long? = null, sent: Boolean = true) =
        ChatMessage(clientId = id, id = if (sent) 1L else null, senderId = "a", recipientId = "b", body = id, createdAtMillis = 0, pinnedAtMillis = pinnedAt)

    @Test
    fun newestPinComesFirst() {
        val pins = pinnedOf(listOf(msg("x", 10), msg("y"), msg("z", 30), msg("w", 20).copy(deleted = true)))
        assertEquals(listOf("z", "x"), pins.map { it.clientId })
    }

    @Test
    fun onlyThreePinsAreKept() {
        val refs = (1..4).map { MessageRef("a", "m$it") to it.toLong() * 100 }
        assertEquals(listOf(MessageRef("a", "m1")), overflowPins(refs))
        assertTrue(overflowPins(refs.take(3)).isEmpty())
    }

    @Test
    fun whatCanBePinned() {
        assertTrue(canPin(msg("x")))
        assertFalse(canPin(msg("x", sent = false)))
        assertFalse(canPin(msg("x").copy(deleted = true)))
        assertFalse(canPin(msg("x").copy(attachment = Attachment(AttachmentKind.image, "image/jpeg", 1, viewOnce = true))))
    }

    @Test
    fun theBarCyclesThroughPins() {
        assertEquals(1, nextPin(0, 3))
        assertEquals(0, nextPin(2, 3))
        assertEquals(0, nextPin(0, 0))
    }
}
