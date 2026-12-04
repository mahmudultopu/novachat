package app.novachat.ui.communities

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.novachat.R
import app.novachat.data.ApiException
import app.novachat.data.Community
import app.novachat.data.Group
import app.novachat.data.MAX_CHANNEL_DESCRIPTION
import app.novachat.data.MAX_CHANNEL_NAME
import app.novachat.data.communityNameProblem
import app.novachat.data.communitySummary
import app.novachat.ui.appContainer
import app.novachat.ui.common.Avatar
import app.novachat.ui.common.EmptyState
import app.novachat.ui.common.GradientIconFab
import kotlinx.coroutines.launch

/** Your communities: groups brought together under one name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunitiesScreen(onBack: () -> Unit, openCommunity: (String) -> Unit) {
    val api = appContainer().chats.communities
    var list by remember { mutableStateOf<List<Community>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        try {
            list = api.mine()
            error = null
        } catch (e: ApiException) {
            error = e.message
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Communities") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = { GradientIconFab(painterResource(R.drawable.ic_group), "New community") { creating = true } },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val shown = list
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) } }
            when {
                shown == null && error == null -> item {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                shown.isNullOrEmpty() -> item {
                    EmptyState(
                        art = R.drawable.ill_chats,
                        title = "Bring your groups together",
                        body = "A community keeps related groups in one place, like a school's class groups, " +
                            "with announcements that reach everyone in them.",
                        action = "Start a community",
                        onAction = { creating = true },
                    )
                }
                else -> items(shown, key = { it.id }) { c ->
                    Row(
                        Modifier.fillMaxWidth().clickable { openCommunity(c.id) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(c.name, c.id)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                communitySummary(c),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
    if (creating) {
        CommunityDialog(
            initial = null,
            onDismiss = { creating = false },
            onSave = { name, description, groups ->
                val c = api.create(name, description, groups)
                creating = false
                reload++
                openCommunity(c.id)
            },
        )
    }
}

/** Naming a community, and for a new one, picking groups you run to put in it. */
@Composable
internal fun CommunityDialog(
    initial: Community?,
    onDismiss: () -> Unit,
    onSave: suspend (name: String, description: String, groups: List<String>) -> Unit,
) {
    val api = appContainer().chats.communities
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var description by remember { mutableStateOf(initial?.description.orEmpty()) }
    var candidates by remember { mutableStateOf<List<Group>>(emptyList()) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (initial == null) candidates = api.groupsIRun() }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (initial == null) "New community" else "Edit community") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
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
                    label = { Text("What's it for? (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (initial == null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (candidates.isEmpty()) "You can add groups you're an admin of later." else "Groups to include (you're an admin of these)",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    candidates.forEach { g ->
                        Row(
                            Modifier.fillMaxWidth().clickable { picked = if (g.id in picked) picked - g.id else picked + g.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = g.id in picked, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                            Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                val problem = communityNameProblem(name)
                if (problem != null) {
                    error = problem
                    return@TextButton
                }
                busy = true
                scope.launch {
                    try {
                        onSave(name.trim(), description.trim(), picked.toList())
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
