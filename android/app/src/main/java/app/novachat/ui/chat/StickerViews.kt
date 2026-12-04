package app.novachat.ui.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.novachat.data.NOVA_STICKERS
import app.novachat.data.NovaSticker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A built-in sticker: a big emoji and a word on a slightly tilted white card. */
@Composable
fun NovaStickerArt(sticker: NovaSticker, size: Dp) {
    val scale = size.value / 120f
    Surface(
        shape = RoundedCornerShape(28.dp * scale),
        color = Color.White,
        shadowElevation = 3.dp * scale,
        modifier = Modifier.size(size).rotate(if (sticker.id.hashCode() % 2 == 0) -4f else 4f),
    ) {
        Column(
            Modifier.fillMaxSize().padding(6.dp * scale),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(sticker.emoji, fontSize = (50 * scale).sp)
            Text(
                sticker.word,
                color = Color(sticker.color),
                fontSize = (15 * scale).sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** A sticker someone made from a photo: rounded, with a white edge like a die-cut sticker. */
@Composable
fun PhotoStickerArt(image: Bitmap?, size: Dp) {
    Box(
        Modifier.size(size).rotate(-3f).clip(RoundedCornerShape(26.dp))
            .border(4.dp, Color.White, RoundedCornerShape(26.dp))
            .background(Color.Black.copy(alpha = 0.08f)),
    ) {
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/**
 * The sticker picker: NovaChat's own pack, and the stickers you made from
 * photos. Long-press one of yours to delete it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerPicker(
    mine: List<File>,
    onNova: (NovaSticker) -> Unit,
    onMine: (File) -> Unit,
    onCreate: () -> Unit,
    onDelete: (File) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<File?>(null) }
    Column(Modifier.fillMaxWidth().height(420.dp)) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Nova") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("My stickers") })
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tab == 0) {
                items(NOVA_STICKERS, key = { it.id }) { s ->
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(20.dp)).combinedClickable(onClick = { onNova(s) }),
                        contentAlignment = Alignment.Center,
                    ) { NovaStickerArt(s, 84.dp) }
                }
            } else {
                item(key = "new") {
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .combinedClickable(onClick = onCreate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text("From a photo", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
                items(mine, key = { it.path }) { f ->
                    val image by produceState<Bitmap?>(null, f) { value = withContext(Dispatchers.IO) { decodeSmall(f) } }
                    Box(
                        Modifier.aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                            .combinedClickable(onClick = { onMine(f) }, onLongClick = { deleting = f }),
                        contentAlignment = Alignment.Center,
                    ) { PhotoStickerArt(image, 80.dp) }
                }
            }
        }
    }
    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this sticker?") },
            text = { Text("It's removed from My stickers. Chats you already sent it in keep it.") },
            confirmButton = {
                TextButton(onClick = { deleting = null; onDelete(f) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

private fun decodeSmall(f: File): Bitmap? {
    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
    return BitmapFactory.decodeFile(f.path, opts)
}
