package app.novachat.ui.channels

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.novachat.R
import app.novachat.data.ApiException
import app.novachat.data.Channel
import app.novachat.data.MAX_CHANNEL_DESCRIPTION
import app.novachat.data.MAX_CHANNEL_NAME
import app.novachat.data.channelNameProblem
import app.novachat.data.followersText
import app.novachat.data.isoMillis
import app.novachat.ui.appContainer
import app.novachat.ui.common.Avatar
import app.novachat.ui.common.EmptyState
import app.novachat.ui.common.GradientIconFab
import app.novachat.ui.common.ListSection
import app.novachat.ui.common.TabTopBar
import app.novachat.ui.common.formatListTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Channels tab: the channels you run or follow, and finding new ones.
 * Channels are one-way updates; anyone can follow, only the owner posts.
 */
@Composable
fun ChannelsScreen(openChannel: (String) -> Unit, modifier: Modifier = Modifier) {
    val api = appContainer().chats.channels
    val scope = rememberCoroutineScope()
    var mine by remember { mutableStateOf<List<Channel>?>(null) }
    var popular by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var creating by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        try {
            mine = api.mine()
            popular = api.search("").filter { !it.mine && !it.following }.take(10)
            error = null
        } catch (e: ApiException) {
            error = e.message
        }
    }
    // A new post moves its channel to the top.
    LaunchedEffect(Unit) { api.newPosts.collect { reload++ } }
    LaunchedEffect(query, searching) {
        if (!searching) return@LaunchedEffect
        delay(300)
        results = try {
            api.search(query.trim())
        } catch (e: ApiException) {
            emptyList()
        }
    }
    fun follow(c: Channel) {
        scope.launch {
            try {
                val updated = api.follow(c.id, !c.following)
                results = results.map { if (it.id == c.id) updated else it }
                reload++
            } catch (e: ApiException) {
                error = e.message
            }
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (searching) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { searching = false; query = "" }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search")
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(MAX_CHANNEL_NAME) },
                        placeholder = { Text("Find channels") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                TabTopBar("Channels") {
                    IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Find channels") }
                }
            }
        },
        floatingActionButton = {
            if (!searching) GradientIconFab(painterResource(R.drawable.ic_channels), "New channel") { creating = true }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = mine
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (searching) {
                if (results.isEmpty()) {
                    item {
                        Text(
                            if (query.isBlank()) "Type a name to find a channel" else "No channels found",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                items(results, key = { "r" + it.id }) { c -> ChannelRow(c, onClick = { openChannel(c.id) }, onFollow = { follow(c) }) }
                return@LazyColumn
            }
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) } }
            when {
                list == null && error == null -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                list.isNullOrEmpty() -> item {
                    EmptyState(
                        art = R.drawable.ill_status,
                        title = "Follow what you care about",
                        body = "Channels are one-way updates from people and groups. Follow one to see its posts here, " +
                            "or start your own with the button below.",
                        action = "Find channels",
                        onAction = { searching = true },
                    )
                }
                else -> {
                    item { ListSection("Your channels") }
                    items(list, key = { it.id }) { c -> ChannelRow(c, onClick = { openChannel(c.id) }, onFollow = null) }
                }
            }
            if (popular.isNotEmpty()) {
                item { ListSection("Find channels to follow") }
                items(popular, key = { "p" + it.id }) { c -> ChannelRow(c, onClick = { openChannel(c.id) }, onFollow = { follow(c) }) }
            }
        }
    }

    if (creating) {
        ChannelDialog(
            title = "New channel",
            initial = null,
            onDismiss = { creating = false },
            onSave = { name, description ->
                val c = api.create(name, description)
                creating = false
                reload++
                openChannel(c.id)
            },
        )
    }
}

@Composable
private fun ChannelRow(c: Channel, onClick: () -> Unit, onFollow: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(c.name, c.id)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = when {
                c.mine -> "Your channel · " + followersText(c.followers)
                else -> followersText(c.followers)
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        when {
            onFollow != null && !c.mine -> {
                if (c.following) {
                    OutlinedButton(onClick = onFollow) { Text("Following") }
                } else {
                    FilledTonalButton(onClick = onFollow) { Text("Follow") }
                }
            }
            c.lastPostAt != null -> Text(
                formatListTime(isoMillis(c.lastPostAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Naming a new channel, or renaming yours. */
@Composable
internal fun ChannelDialog(
    title: String,
    initial: Channel?,
    onDismiss: () -> Unit,
    onSave: suspend (name: String, description: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var description by remember { mutableStateOf(initial?.description.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(MAX_CHANNEL_NAME); error = null },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(MAX_CHANNEL_DESCRIPTION) },
                    label = { Text("What's it about? (optional)") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Anyone can find and follow a channel. Posts aren't end-to-end encrypted, and followers can't see each other.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val problem = channelNameProblem(name)
                if (problem != null) {
                    error = problem
                    return@TextButton
                }
                busy = true
                scope.launch {
                    try {
                        onSave(name.trim(), description.trim())
                    } catch (e: ApiException) {
                        error = e.message
                    }
                    busy = false
                }
            }) { Text(if (initial == null) "Create" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}
