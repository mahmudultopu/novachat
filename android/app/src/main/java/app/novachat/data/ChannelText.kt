package app.novachat.data

import java.time.OffsetDateTime
import java.util.Locale

/** "No followers", "1 follower", "950 followers", "1.2K followers", "3.4M followers". */
fun followersText(n: Int): String = when {
    n <= 0 -> "No followers"
    n == 1 -> "1 follower"
    n < 1_000 -> "$n followers"
    n < 1_000_000 -> compact(n / 1_000.0) + "K followers"
    else -> compact(n / 1_000_000.0) + "M followers"
}

private fun compact(v: Double): String =
    if (v >= 100 || v == Math.floor(v)) v.toInt().toString() else String.format(Locale.US, "%.1f", Math.floor(v * 10) / 10)

/** What's wrong with a channel name, or null when it's fine. Matches the server's limits. */
fun channelNameProblem(name: String): String? = when {
    name.isBlank() -> "Give the channel a name"
    name.trim().length > MAX_CHANNEL_NAME -> "Names can be at most $MAX_CHANNEL_NAME characters"
    else -> null
}

/** A server time as milliseconds, or 0 when it can't be read. */
fun isoMillis(iso: String?): Long = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0L

/** Adds a new post to a list kept newest first, without showing it twice. */
fun withPost(posts: List<ChannelPost>, post: ChannelPost): List<ChannelPost> =
    (listOf(post) + posts.filter { it.id != post.id }).sortedByDescending { isoMillis(it.createdAt) }

/** The post as it looks after you react with [emoji], or take your reaction back with "". */
fun reacted(post: ChannelPost, emoji: String): ChannelPost {
    val counts = post.reactions.toMutableMap()
    post.myReaction?.takeIf { it.isNotEmpty() }?.let { old ->
        val left = (counts[old] ?: 1) - 1
        if (left > 0) counts[old] = left else counts.remove(old)
    }
    if (emoji.isNotEmpty()) counts[emoji] = (counts[emoji] ?: 0) + 1
    return post.copy(reactions = counts, myReaction = emoji.ifEmpty { null })
}

const val MAX_CHANNEL_NAME = 60
const val MAX_CHANNEL_DESCRIPTION = 500
const val MAX_CHANNEL_POST = 4000

/** What's wrong with a community name, or null when it's fine. */
fun communityNameProblem(name: String): String? = when {
    name.isBlank() -> "Give the community a name"
    name.trim().length > MAX_CHANNEL_NAME -> "Names can be at most $MAX_CHANNEL_NAME characters"
    else -> null
}

/** "3 groups · 120 members", for the communities list. */
fun communitySummary(c: Community): String {
    val groups = if (c.groups.size == 1) "1 group" else "${c.groups.size} groups"
    val members = if (c.members == 1) "1 member" else "${c.members} members"
    return "$groups · $members"
}

/** Adds an announcement to a list kept newest first, without showing it twice. */
fun withAnnouncement(list: List<Announcement>, a: Announcement): List<Announcement> =
    (listOf(a) + list.filter { it.id != a.id }).sortedByDescending { isoMillis(it.createdAt) }
