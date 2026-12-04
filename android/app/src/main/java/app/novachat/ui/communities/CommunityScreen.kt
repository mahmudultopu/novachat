package app.novachat.ui.communities

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.novachat.data.Announcement
import app.novachat.data.ApiException
import app.novachat.data.Community
import app.novachat.data.CommunityGroup
import app.novachat.data.Group
import app.novachat.data.MAX_CHANNEL_POST
import app.novachat.data.communitySummary
import app.novachat.data.isoMillis
import app.novachat.data.withAnnouncement
import app.novachat.ui.appContainer
import app.novachat.ui.common.Avatar
import app.novachat.ui.common.ListSection
import app.novachat.ui.common.formatListTime
import app.novachat.ui.common.formatTime
import kotlinx.coroutines.launch

/** A community: its announcements, and the groups in it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityScreen(communityId: String, onBack: () -> Unit, openChat: (String) -> Unit) {
    val api = appContainer().chats.communities
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var community by remember { mutableStateOf<Community?>(null) }
    var announcements by remember { mutableStateOf<List<Announcement>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var announcing by remember { mutableStateOf(false) }
    var addingGroup by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<CommunityGroup?>(null) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    LaunchedEffect(communityId) {
        try {
            community = api.get(communityId)
            announcements = api.announcements(communityId)
        } catch (e: ApiException) {
            error = e.message
        }
    }
    LaunchedEffect(communityId) {
        api.newAnnouncements.collect { a -> if (a.communityId == communityId) announcements = withAnnouncement(announcements, a) }
    }

    val c = community
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    if (c != null) {
                        Column {
                            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(communitySummary(c), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    if (c?.mine == true) {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Edit community") }, onClick = { menu = false; editing = true })
                                DropdownMenuItem(
                                    text = { Text("Delete community", color = MaterialTheme.colorScheme.error) },
                                    onClick = { menu = false; deleting = true },
                                )
                            }
                        }
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (c == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                else CircularProgressIndicator()
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (c.description.isNotBlank()) {
                item {
                    Text(
                        c.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ListSection("Announcements", Modifier.weight(1f))
                    if (c.mine) TextButton(onClick = { announcing = true }, modifier = Modifier.padding(end = 8.dp)) { Text("Announce") }
                }
            }
            if (announcements.isEmpty()) {
                item {
                    Text(
                        if (c.mine) "Announcements reach everyone in the community's groups." else "No announcements yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            items(announcements.take(SHOWN_ANNOUNCEMENTS), key = { "a" + it.id }) { a ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(a.body, style = MaterialTheme.typography.bodyLarge)
                        val millis = isoMillis(a.createdAt)
                        Text(
                            formatListTime(millis).let { day -> if (day == formatTime(millis)) day else "$day ${formatTime(millis)}" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.End),
                        )
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ListSection("Groups", Modifier.weight(1f))
                    if (c.mine) {
                        IconButton(onClick = { addingGroup = true }, modifier = Modifier.padding(end = 4.dp)) { Icon(Icons.Filled.Add, "Add a group") }
                    }
                }
            }
            items(c.groups, key = { "g" + it.id }) { g ->
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            when {
                                g.joined -> openChat(g.id)
                                c.mine -> removing = g
                                else -> toast("Ask an admin of ${g.name} to add you")
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(g.name, g.id, size = 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (g.members == 1) "1 member" else "${g.members} members") + if (g.joined) "" else " · You're not in this group",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (c.mine && g.joined) {
                        TextButton(onClick = { removing = g }) { Text("Remove") }
                    }
                }
            }
        }
    }

    if (editing && c != null) {
        CommunityDialog(
            initial = c,
            onDismiss = { editing = false },
            onSave = { name, description, _ ->
                community = api.update(c.id, name, description)
                editing = false
            },
        )
    }
    if (announcing && c != null) {
        AnnounceDialog(
            onDismiss = { announcing = false },
            onSend = { body ->
                announcements = withAnnouncement(announcements, api.announce(c.id, body))
                announcing = false
            },
        )
    }
    if (addingGroup && c != null) {
        AddGroupDialog(
            exclude = c.groups.map { it.id }.toSet(),
            onDismiss = { addingGroup = false },
            onPick = { g ->
                addingGroup = false
                scope.launch {
                    try {
                        community = api.addGroup(c.id, g.id)
                    } catch (e: ApiException) {
                        toast(e.message)
                    }
                }
            },
        )
    }
    removing?.let { g ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${g.name}?") },
            text = { Text("The group keeps its members and chat. It just won't be part of this community any more.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        try {
                            community = api.removeGroup(communityId, g.id)
                        } catch (e: ApiException) {
                            toast(e.message)
                        }
                    }
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    if (deleting && c != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${c.name}?") },
            text = { Text("Its announcements are deleted. The groups stay as ordinary groups.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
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
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun AnnounceDialog(onDismiss: () -> Unit, onSend: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("New announcement") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(MAX_CHANNEL_POST); error = null },
                    placeholder = { Text("Everyone in the community's groups will see this") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        onSend(text.trim())
                    } catch (e: ApiException) {
                        error = e.message
                    }
                    busy = false
                }
            }) { Text("Send") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}

@Composable
private fun AddGroupDialog(exclude: Set<String>, onDismiss: () -> Unit, onPick: (Group) -> Unit) {
    val api = appContainer().chats.communities
    var groups by remember { mutableStateOf<List<Group>?>(null) }
    LaunchedEffect(Unit) { groups = api.groupsIRun().filter { it.id !in exclude } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a group") },
        text = {
            val list = groups
            Column {
                when {
                    list == null -> CircularProgressIndicator()
                    list.isEmpty() -> Text("You can add groups you're an admin of. You don't run any others yet.")
                    else -> list.forEach { g ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(g) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(g.name, g.id, size = 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val SHOWN_ANNOUNCEMENTS = 50
