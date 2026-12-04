package app.novachat.data

/**
 * A sticker built into NovaChat: a big emoji and a word on a die-cut card.
 * Only the ID travels in a message, so these cost nothing to send.
 */
data class NovaSticker(val id: String, val emoji: String, val word: String, val color: Long)

/** The "Nova" pack, in picker order. Never reuse or rename an ID: old messages point at it. */
val NOVA_STICKERS = listOf(
    NovaSticker("nova/hello", "👋", "Hello!", 0xFF3D8BD9),
    NovaSticker("nova/thanks", "🙏", "Thanks", 0xFF2FA36B),
    NovaSticker("nova/lol", "😂", "LOL", 0xFFF29B38),
    NovaSticker("nova/love", "😍", "Love it", 0xFFE0457B),
    NovaSticker("nova/ok", "👌", "Okay", 0xFF5B6CD9),
    NovaSticker("nova/yes", "👍", "Yes!", 0xFF2FA36B),
    NovaSticker("nova/no", "🙅", "Nope", 0xFFD9583D),
    NovaSticker("nova/wow", "😮", "Wow", 0xFF8E5BD9),
    NovaSticker("nova/sad", "🥺", "Aww", 0xFF4A90A4),
    NovaSticker("nova/party", "🥳", "Party!", 0xFFE0457B),
    NovaSticker("nova/coffee", "☕", "Coffee?", 0xFF8A5A3C),
    NovaSticker("nova/sleep", "😴", "Good night", 0xFF5B6CD9),
    NovaSticker("nova/morning", "🌞", "Good morning", 0xFFF2A516),
    NovaSticker("nova/busy", "🏃", "On my way", 0xFF3D8BD9),
    NovaSticker("nova/think", "🤔", "Hmm…", 0xFF6B7A8F),
    NovaSticker("nova/fire", "🔥", "Awesome", 0xFFD9583D),
)

private val byId = NOVA_STICKERS.associateBy { it.id }

fun novaSticker(id: String): NovaSticker? = byId[id]

/** "😂 Sticker", for the chat list and notifications. Unknown IDs (from a newer app) still read well. */
fun stickerLabel(id: String?): String = (id?.let(::novaSticker)?.emoji ?: "✨") + " Sticker"

/** Whether a received sticker ID looks like one: short, and only letters, digits and a few marks. */
fun isValidStickerId(id: String): Boolean = id.length in 3..40 && id.all { it.isLetterOrDigit() || it in "/_-" }
