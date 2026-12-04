package app.novachat.data

import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ViewOnceTest {
    @Test
    fun theFlagTravelsInTheMessage() {
        val a = Attachment(AttachmentKind.image, "image/jpeg", 1200, id = "b1", key = "k", digest = "d", viewOnce = true)
        val json = NovaJson.encodeToString(a)
        assertTrue("\"view_once\":true" in json)
        val back = NovaJson.decodeFromString<Attachment>(json)
        assertTrue(back.viewOnce)
        assertFalse(back.opened)
    }

    @Test
    fun olderMessagesAreNotViewOnce() {
        val back = NovaJson.decodeFromString<Attachment>("""{"kind":"image","mime":"image/jpeg","size":5}""")
        assertFalse(back.viewOnce)
        assertFalse(back.opened)
    }

    @Test
    fun openingWipesTheKey() {
        val a = Attachment(AttachmentKind.video, "video/mp4", 9, id = "b1", key = "k", digest = "d", thumb = "t", viewOnce = true)
        val wiped = a.copy(id = null, key = null, digest = null, thumb = null, opened = true)
        val back = NovaJson.decodeFromString<Attachment>(NovaJson.encodeToString(wiped))
        assertTrue(back.opened)
        assertEquals(null, back.key)
        assertEquals(null, back.thumb)
    }
}
