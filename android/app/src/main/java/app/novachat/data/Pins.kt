package app.novachat.data

/** A chat shows at most this many pinned messages; pinning another drops the oldest pin. */
const val MAX_PINS = 3

/** The chat's pinned messages, the most recently pinned first. */
fun pinnedOf(messages: List<ChatMessage>): List<ChatMessage> =
    messages.filter { it.pinnedAtMillis != null && !it.deleted }.sortedByDescending { it.pinnedAtMillis }

/** The oldest pins past [MAX_PINS], which should be unpinned. */
fun overflowPins(pins: List<Pair<MessageRef, Long>>): List<MessageRef> =
    pins.sortedByDescending { it.second }.drop(MAX_PINS).map { it.first }

/** Sent messages with something to show can be pinned; view-once ones can't. */
fun canPin(m: ChatMessage): Boolean =
    m.id != null && !m.deleted && !m.undecryptable && !m.system && m.callLog == null && m.attachment?.viewOnce != true

/** After showing pin [current] of [count], the next one to show (they cycle). */
fun nextPin(current: Int, count: Int): Int = if (count <= 0) 0 else (current + 1) % count
