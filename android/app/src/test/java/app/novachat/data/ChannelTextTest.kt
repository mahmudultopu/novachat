package app.novachat.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChannelTextTest {
    @Test
    fun followerCountsReadWell() {
        assertEquals("No followers", followersText(0))
        assertEquals("1 follower", followersText(1))
        assertEquals("950 followers", followersText(950))
        assertEquals("1.2K followers", followersText(1_250))
        assertEquals("12K followers", followersText(12_000))
        assertEquals("340K followers", followersText(340_999))
        assertEquals("3.4M followers", followersText(3_480_000))
    }

    @Test
    fun namesAreChecked() {
        assertEquals("Give the channel a name", channelNameProblem("  "))
        assertEquals("Names can be at most 60 characters", channelNameProblem("x".repeat(61)))
        assertNull(channelNameProblem("Dhaka Weather"))
    }

    @Test
    fun newPostsGoOnTopOnce() {
        val old = ChannelPost("1", "c", "old", "2026-12-01T10:00:00Z")
        val new = ChannelPost("2", "c", "new", "2026-12-02T10:00:00+06:00")
        val list = withPost(withPost(listOf(old), new), new)
        assertEquals(listOf("2", "1"), list.map { it.id })
    }

    @Test
    fun reactingUpdatesCounts() {
        val p = ChannelPost("1", "c", "hi", "2026-12-01T10:00:00Z", reactions = mapOf("👍" to 2))
        val liked = reacted(p, "❤️")
        assertEquals(mapOf("👍" to 2, "❤️" to 1), liked.reactions)
        val switched = reacted(liked, "👍")
        assertEquals(mapOf("👍" to 3), switched.reactions)
        val back = reacted(switched, "")
        assertEquals(mapOf("👍" to 2), back.reactions)
        assertNull(back.myReaction)
    }
}

class CommunityTextTest {
    @Test
    fun summariesReadWell() {
        val c = Community("1", "School", members = 1, groups = listOf(CommunityGroup("g", "Parents")))
        assertEquals("1 group · 1 member", communitySummary(c))
        assertEquals("0 groups · 0 members", communitySummary(Community("2", "Empty")))
        assertEquals("Give the community a name", communityNameProblem(""))
        assertNull(communityNameProblem("School"))
    }

    @Test
    fun newAnnouncementsGoOnTopOnce() {
        val a = Announcement("1", "c", "old", "2026-12-01T10:00:00Z")
        val b = Announcement("2", "c", "new", "2026-12-02T10:00:00Z")
        assertEquals(listOf("2", "1"), withAnnouncement(withAnnouncement(listOf(a), b), b).map { it.id })
    }
}
