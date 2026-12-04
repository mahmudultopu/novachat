package app.novachat.data

import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StickersTest {
    @Test
    fun theBuiltInPackIsSound() {
        assertEquals(NOVA_STICKERS.size, NOVA_STICKERS.map { it.id }.toSet().size)
        assertTrue(NOVA_STICKERS.all { isValidStickerId(it.id) && it.id.startsWith("nova/") })
        assertEquals("Thanks", novaSticker("nova/thanks")?.word)
        assertNull(novaSticker("nova/missing"))
    }

    @Test
    fun labelsReadWell() {
        assertEquals("😂 Sticker", stickerLabel("nova/lol"))
        // A sticker from a newer version of the app.
        assertEquals("✨ Sticker", stickerLabel("nova/someday"))
        assertEquals("✨ Sticker", stickerLabel(null))
    }

    @Test
    fun junkIdsAreRefused() {
        assertFalse(isValidStickerId(""))
        assertFalse(isValidStickerId("x".repeat(41)))
        assertFalse(isValidStickerId("nova/<script>"))
        assertTrue(isValidStickerId("nova/good_night-2"))
    }

    @Test
    fun stickersSurviveTheTrip() {
        val content = MessageContent(sticker = "nova/hello")
        assertEquals("nova/hello", NovaJson.decodeFromString<MessageContent>(NovaJson.encodeToString(content)).sticker)
        val photo = Attachment(kind = AttachmentKind.image, mime = "image/jpeg", size = 10, sticker = true)
        assertTrue(NovaJson.decodeFromString<Attachment>(NovaJson.encodeToString(photo)).sticker)
        // Older messages have no sticker flag: still a plain photo.
        assertFalse(NovaJson.decodeFromString<Attachment>("""{"kind":"image","mime":"image/jpeg","size":10}""").sticker)
    }
}
