package app.novachat.ui.channels

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.novachat.data.ApiException
import app.novachat.data.Channel
import app.novachat.data.ChannelPost
import app.novachat.data.MAX_CHANNEL_POST
import app.novachat.data.followersText
import app.novachat.data.isoMillis
import app.novachat.data.reacted
import app.novachat.data.withPost
import app.novachat.ui.common.Avatar
import app.novachat.ui.appContainer
import app.novachat.ui.common.formatListTime
import app.novachat.ui.common.formatTime
import kotlinx.coroutines.launch

private val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

/** One channel: its posts, newest at the bottom, and a box to post in if it's yours. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(channelId: String, onBack: () -> Unit) {
    val api = appContainer().chats.channels
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var channel by remember { mutableStateOf<Channel?>(null) }
    var posts by remember { mutableStateOf<List<ChannelPost>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deletingChannel by remember { mutableStateOf(false) }
    var deletingPost by remember { mutableStateOf<ChannelPost?>(null) }
    var reachedStart by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    LaunchedEffect(channelId) {
        try {
            channel = api.get(channelId)
            posts = api.posts(channelId)
        } catch (e: ApiException) {
            error = e.message
        }
    }
    LaunchedEffect(channelId) {
        api.newPosts.collect { p -> if (p.channelId == channelId) posts = withPost(posts.orEmpty(), p) }
    }
    // Older posts load as you scroll up to the oldest one shown.
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index to listState.layoutInfo.totalItemsCount }
            .collect { (last, total) ->
                val shown = posts ?: return@collect
                if (reachedStart || shown.isEmpty() || last == null || last < total - 2) return@collect
                try {
                    val older = api.posts(channelId, before = shown.last().createdAt)
                    if (older.isEmpty()) reachedStart = true else posts = shown + older.filter { o -> shown.none { it.id == o.id } }
                } catch (e: ApiException) {
                    reachedStart = true
                }
            }
    }
    fun react(p: ChannelPost, emoji: String) {
        val next = if (p.myReaction == emoji) "" else emoji
        posts = posts?.map { if (it.id == p.id) reacted(it, next) else it }
        scope.launch {
            try {
                api.react(channelId, p.id, next)
            } catch (e: ApiException) {
                toast(e.message)
            }
        }
    }

    val c = channel
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    if (c != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(c.name, c.id, size = 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(followersText(c.followers), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                },
                actions = {
                    if (c != null && !c.mine && !c.following) {
                        FilledTonalButton(onClick = {
                            scope.launch {
                                try {
                                    channel = api.follow(c.id, true)
                                } catch (e: ApiException) {
                                    toast(e.message)
                                }
                            }
                        }) { Text("Follow") }
                    }
                    if (c != null && (c.mine || c.following)) {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (c.mine) {
                                    DropdownMenuItem(text = { Text("Edit channel") }, onClick = { menu = false; editing = true })
                                    DropdownMenuItem(
                                        text = { Text("Delete channel", color = MaterialTheme.colorScheme.error) },
                                        onClick = { menu = false; deletingChannel = true },
                                    )
                                } else {
                                    DropdownMenuItem(text = { Text("Unfollow") }, onClick = {
                                        menu = false
                                        scope.launch {
                                            try {
                                                channel = api.follow(c.id, false)
                                            } catch (e: ApiException) {
                                                toast(e.message)
                                            }
                                        }
                                    })
                                }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (c?.mine == true) {
                Row(
                    Modifier.fillMaxWidth().imePadding().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.take(MAX_CHANNEL_POST) },
                        placeholder = { Text("Post to your followers") },
                        maxLines = 6,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(
                        enabled = draft.isNotBlank() && !sending,
                        shape = CircleShape,
                        onClick = {
                            sending = true
                            scope.launch {
                                try {
                                    posts = withPost(posts.orEmpty(), api.post(channelId, draft.trim()))
                                    draft = ""
                                    listState.animateScrollToItem(0)
                                } catch (e: ApiException) {
                                    toast(e.message)
                                }
                                sending = false
                            }
                        },
                        modifier = Modifier.padding(bottom = 2.dp),
                    ) { Icon(Icons.AutoMirrored.Filled.Send, "Post") }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = posts
        when {
            error != null && list == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
            }
            list == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list, key = { it.id }) { p ->
                    PostCard(
                        p,
                        onReact = { emoji -> react(p, emoji) },
                        onLongPress = { if (c?.mine == true) deletingPost = p },
                    )
                }
                item(key = "about") { AboutChannel(c, empty = list.isEmpty()) }
            }
        }
    }

    if (editing && c != null) {
        ChannelDialog(
            title = "Edit channel",
            initial = c,
            onDismiss = { editing = false },
            onSave = { name, description ->
                channel = api.update(c.id, name, description)
                editing = false
            },
        )
    }
    if (deletingChannel && c != null) {
        AlertDialog(
            onDismissRequest = { deletingChannel = false },
            title = { Text("Delete ${c.name}?") },
            text = { Text("The channel and all its posts are deleted for everyone. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    deletingChannel = false
                    scope.launch {
                        try {
                            api.delete(c.id)
                            onBack()
                        } catch (e: ApiException) {
                            toast(e.message)
                        }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletingChannel = false }) { Text("Cancel") } },
        )
    }
    deletingPost?.let { p ->
        AlertDialog(
            onDismissRequest = { deletingPost = null },
            title = { Text("Delete this post?") },
            text = { Text("It's removed for all your followers.") },
            confirmButton = {
                TextButton(onClick = {
                    deletingPost = null
                    scope.launch {
                        try {
                            api.deletePost(channelId, p.id)
                            posts = posts?.filter { it.id != p.id }
                        } catch (e: ApiException) {
                            toast(e.message)
                        }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletingPost = null }) { Text("Cancel") } },
        )
    }
}

/** The top of the channel: what it's about, and that posts aren't end-to-end encrypted. */
@Composable
private fun AboutChannel(c: Channel?, empty: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (c != null && c.description.isNotBlank()) {
            Text(
                c.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 10.dp))
                Text(
                    "Channel posts are public to followers, so they aren't end-to-end encrypted. Followers can't see who else follows.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.widthIn(max = 280.dp),
                )
            }
        }
        if (empty) {
            Text(
                if (c?.mine == true) "Write your first post below." else "No posts yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun PostCard(p: ChannelPost, onReact: (String) -> Unit, onLongPress: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .combinedClickable(onClick = { picking = !picking }, onLongClick = onLongPress)
                .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        ) {
            Text(p.body, style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    p.reactions.entries.sortedByDescending { it.value }.forEach { (emoji, n) ->
                        val mine = p.myReaction == emoji
                        Surface(
                            onClick = { onReact(emoji) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text("$emoji $n", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                }
                val millis = isoMillis(p.createdAt)
                Text(
                    formatListTime(millis).let { day -> if (day == formatTime(millis)) day else "$day ${formatTime(millis)}" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (picking) {
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    QUICK_REACTIONS.forEach { emoji ->
                        Surface(
                            onClick = { picking = false; onReact(emoji) },
                            shape = CircleShape,
                            color = if (p.myReaction == emoji) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        ) { Text(emoji, modifier = Modifier.padding(8.dp)) }
                    }
                }
            }
        }
    }
}
